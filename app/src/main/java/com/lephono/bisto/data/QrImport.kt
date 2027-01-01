package com.lephono.bisto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.lephono.bisto.core.QrPayload

/**
 * Item 16 (1.9.28): QR scan import. Decoding is ZXing core (already
 * a dependency for QR sharing); capture is the system camera intent
 * or a picked image, so no camera library is added. The decoded
 * payload is parsed as vCard (Lephono's own share format, X-
 * properties included), MECARD, tel:/sms: or a bare number, and is
 * only ever saved after the owner's preview confirmation.
 */
object QrImport {

    /** What a scan produced, before any save decision. */
    sealed class ScanResult {
        /** A contact payload ready for preview. */
        data class Contact(
            val parsed: VCard.Parsed,
            val kind: QrPayload.Kind
        ) : ScanResult()

        /** Decoded fine, but it is not a contact (URL, Wi-Fi, text…). */
        data class NotContact(val text: String) : ScanResult()

        /** No QR code could be read from the image at all. */
        object NoCode : ScanResult()
    }

    /** Decode QR (and common 1D) codes from a bitmap; null = none. */
    fun decode(bitmap: Bitmap): String? {
        // Very large camera frames are downscaled first: ZXing is
        // happier and faster around 1600px on the long side.
        val scaled = downscale(bitmap, 1600)
        val width = scaled.width
        val height = scaled.height
        if (width <= 0 || height <= 0) return null
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE,
                BarcodeFormat.DATA_MATRIX,
                BarcodeFormat.AZTEC,
                BarcodeFormat.PDF_417
            ),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
        val reader = MultiFormatReader()
        for (candidate in listOf(
            BinaryBitmap(HybridBinarizer(source)),
            BinaryBitmap(
                com.google.zxing.common.GlobalHistogramBinarizer(source)
            ),
            // Inverted codes (white on black) occur in the wild.
            BinaryBitmap(HybridBinarizer(source.invert()))
        )) {
            try {
                return reader.decode(candidate, hints).text
            } catch (t: Throwable) {
                reader.reset()
            }
        }
        return null
    }

    /** Decode from an image URI (camera capture file / picked image). */
    fun decodeUri(context: Context, uri: Uri): String? {
        val bitmap = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        } catch (t: Throwable) {
            null
        } ?: return null
        return try {
            decode(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /** Parse decoded text into a previewable contact, or say why not. */
    fun parse(text: String): ScanResult {
        val kind = QrPayload.classify(text)
        return when (kind) {
            QrPayload.Kind.VCARD -> {
                val parsed = VCard.parse(text).firstOrNull()
                if (parsed == null) {
                    ScanResult.NotContact(text)
                } else {
                    ScanResult.Contact(parsed, kind)
                }
            }
            QrPayload.Kind.UNKNOWN -> ScanResult.NotContact(text)
            else -> {
                val payload = QrPayload.parse(text)
                    ?: return ScanResult.NotContact(text)
                ScanResult.Contact(
                    VCard.Parsed(
                        name = payload.name.ifBlank {
                            payload.numbers.firstOrNull()
                                ?: payload.emails.firstOrNull() ?: ""
                        },
                        numbers = payload.numbers,
                        birthday = payload.birthday,
                        urls = payload.urls,
                        emails = payload.emails,
                        note = payload.note,
                        company = payload.company
                    ),
                    kind
                )
            }
        }
    }

    fun scanBitmap(bitmap: Bitmap): ScanResult =
        decode(bitmap)?.let(::parse) ?: ScanResult.NoCode

    fun scanUri(context: Context, uri: Uri): ScanResult =
        decodeUri(context, uri)?.let(::parse) ?: ScanResult.NoCode

    /**
     * Save a previewed contact through the existing writer, then its
     * Lephono-local extras (custom fields, groups, tags). Returns
     * the new lookup key, or null when the provider refused the
     * insert — reported honestly by the UI, never as saved.
     */
    fun save(context: Context, parsed: VCard.Parsed): String? {
        val parts = parsed.name.trim().split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        val created = ContactsWriter.addFull(
            context,
            ContactsWriter.NewContact(
                givenName = parts.firstOrNull() ?: parsed.name.trim(),
                familyName = parts.drop(1).joinToString(" "),
                phones = parsed.numbers.map {
                    ContactsWriter.PhoneEntry(it)
                },
                emails = parsed.emails.map {
                    ContactsWriter.EmailEntry(it)
                },
                note = parsed.note,
                birthday = QrPayload.normalizeBirthday(
                    parsed.birthday ?: ""
                ) ?: "",
                websites = parsed.urls,
                company = parsed.company,
                jobTitle = parsed.jobTitle,
                address = parsed.address
            )
        ) ?: return null
        val lookupKey = created.lookupKey ?: return null
        ContactExtras.setJobAndAddress(
            context, lookupKey,
            com.lephono.bisto.core.ContactProfile.JobInfo(
                parsed.jobTitle, parsed.company, parsed.department
            ),
            com.lephono.bisto.core.ContactProfile.AddressInfo(
                street = parsed.street, city = parsed.city,
                country = parsed.country, postalCode = parsed.postalCode,
                mapLink = parsed.mapLink, formatted = parsed.address
            )
        )
        if (parsed.customFields.isNotEmpty() || parsed.pinned ||
            parsed.mapLink.isNotBlank()
        ) {
            ContactMeta.update(context, lookupKey) { meta ->
                meta.copy(
                    customFields = (meta.customFields + parsed.customFields)
                        .distinctBy { it.label.lowercase() to it.value },
                    pinned = meta.pinned || parsed.pinned,
                    mapLink = meta.mapLink.ifBlank { parsed.mapLink },
                    contactName = meta.contactName.ifBlank { parsed.name }
                )
            }
        }
        applyGroups(context, lookupKey, parsed.groups)
        applyTags(context, lookupKey, parsed)
        return lookupKey
    }

    private fun applyGroups(
        context: Context,
        lookupKey: String,
        titles: List<String>
    ) {
        if (titles.isEmpty()) return
        try {
            val repo = GroupsRepo(Db(context))
            val existing = repo.all()
            for (title in titles.map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }) {
                val group = existing.firstOrNull {
                    it.title.equals(title, ignoreCase = true)
                }
                val id = group?.id ?: repo.add(title)
                if (id > 0) repo.setMember(id, lookupKey, true)
            }
        } catch (t: Throwable) {
        }
    }

    private fun applyTags(
        context: Context,
        lookupKey: String,
        parsed: VCard.Parsed
    ) {
        if (parsed.tags.isEmpty()) return
        // Tag definitions land as contact-local (a scanned card must
        // not silently grow the global tag list); field tags keep
        // their phone/email pin, contact tags stay contact-level.
        val ids = ContactTags.idsFor(context, lookupKey).toMutableSet()
        val fieldTags = ContactTags.fieldTagsFor(context, lookupKey)
            .toMutableList()
        for (ref in parsed.tags) {
            val tag = ContactTags.createLocal(
                context, lookupKey, ref.name,
                category = ref.category
            ) ?: continue
            ids.add(tag.id)
            if (ref.kind != null && ref.value.isNotBlank()) {
                fieldTags.add(
                    ContactTags.FieldTag(tag.id, ref.kind, ref.value)
                )
            }
        }
        ContactTags.setFor(context, lookupKey, ids)
        ContactTags.setFieldTags(context, lookupKey, fieldTags)
    }

    private fun downscale(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val scale = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }
}
