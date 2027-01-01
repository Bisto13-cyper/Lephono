package com.lephono.bisto.core

/**
 * App Icon Variants (1.9.28 item 36): pure variant catalogue.
 *
 * Each variant is an activity-alias in the manifest pointing at
 * MainActivity with its own adaptive icon; exactly one alias is
 * enabled at a time and that alias is the launcher entry
 * (platform/AppIconSwitcher.kt does the PackageManager work).
 * MainActivity itself keeps every DIAL/CALL/VIEW filter and carries
 * no LAUNCHER filter, so explicit intents to it (widgets,
 * notifications, dialer role) are unaffected by which alias is on.
 *
 * [aliasSuffix] is appended to the MANIFEST package (the Gradle
 * namespace, com.lephono.bisto), NOT the application package name:
 * android:name=".MainActivityAliasOcean" expands against the
 * namespace, while the debug build's packageName carries the
 * .debug applicationIdSuffix. Building the class name from
 * packageName produced com.lephono.bisto.debug.MainActivityAlias*
 * — a component that does not exist — so every switch on the
 * debug build threw "Unknown component" (1.9.28 device bug).
 * The ComponentName package stays context.packageName; only the
 * class name is namespace-based, identical in debug and release.
 */
object AppIconVariants {

    data class Variant(
        val id: String,
        /** Component class-name suffix, e.g. ".MainActivityAliasOcean". */
        val aliasSuffix: String,
        /** Adaptive-icon resource name, e.g. "ic_launcher_ocean". */
        val iconResourceName: String
    )

    const val DEFAULT_ID = "default"

    val ALL: List<Variant> = listOf(
        Variant(DEFAULT_ID, ".MainActivityAliasDefault", "ic_launcher"),
        Variant("ocean", ".MainActivityAliasOcean", "ic_launcher_ocean"),
        Variant("sunset", ".MainActivityAliasSunset", "ic_launcher_sunset"),
        Variant("grape", ".MainActivityAliasGrape", "ic_launcher_grape"),
        Variant("mint", ".MainActivityAliasMint", "ic_launcher_mint"),
        Variant("rose", ".MainActivityAliasRose", "ic_launcher_rose"),
        Variant("mono", ".MainActivityAliasMono", "ic_launcher_mono")
    )

    fun byId(id: String?): Variant? = ALL.firstOrNull { it.id == id }

    /** Manifest package / Gradle namespace the aliases live under. */
    const val MANIFEST_PACKAGE = "com.lephono.bisto"

    fun componentClassName(variant: Variant): String =
        MANIFEST_PACKAGE + variant.aliasSuffix

    // PackageManager component-enabled states, mirrored so the pick
    // rule is unit-testable without Android.
    const val STATE_DEFAULT = 0
    const val STATE_ENABLED = 1
    const val STATE_DISABLED = 2

    /**
     * Which variant is the launcher entry given each alias's
     * component-enabled state. The manifest ships the default alias
     * enabled and the rest disabled, so before any switch every
     * state reads STATE_DEFAULT and the answer is the default. After
     * a switch exactly one alias is STATE_ENABLED. If a launcher/OEM
     * quirk leaves several enabled, the first in catalogue order
     * wins deterministically; if none is enabled or default (should
     * not happen), the default is reported rather than none.
     */
    fun currentId(statesById: Map<String, Int>): String {
        ALL.firstOrNull { statesById[it.id] == STATE_ENABLED }
            ?.let { return it.id }
        if (statesById[DEFAULT_ID] == STATE_DEFAULT ||
            statesById[DEFAULT_ID] == null
        ) {
            return DEFAULT_ID
        }
        return ALL.firstOrNull { statesById[it.id] == STATE_DEFAULT }?.id
            ?: DEFAULT_ID
    }
}
