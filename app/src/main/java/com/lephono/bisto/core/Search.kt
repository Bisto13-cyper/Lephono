package com.lephono.bisto.core

object Search {

    fun isDigits(q: String): Boolean = q.isNotEmpty() && q.all { it.isDigit() }

    fun contacts(list: List<Contact>, query: String): List<Contact> {
        val q = query.trim()
        if (q.isEmpty()) return list
        return if (isDigits(q)) {
            val digits = Phones.digits(q)
            list.filter { c ->
                c.keys.any { it.startsWith(digits) } ||
                    c.numbers.any { it.normalized.contains(digits) }
            }
        } else {
            val nq = T9.normalizeName(q)
            if (nq.isEmpty()) return list
            list.filter { c ->
                c.sortKey.contains(nq) || c.numbers.any { it.number.contains(q) }
            }
        }
    }

    fun calls(list: List<CallRow>, query: String): List<CallRow> {
        val q = query.trim()
        if (q.isEmpty()) return list
        return if (isDigits(q)) {
            list.filter { it.normalized.contains(q) || (it.name?.contains(q) == true) }
        } else {
            val nq = T9.normalizeName(q)
            list.filter {
                T9.normalizeName(it.name ?: "").contains(nq) ||
                    T9.normalizeName(it.number).contains(nq)
            }
        }
    }

    fun codes(list: List<CodeEntry>, query: String): List<CodeEntry> {
        val q = query.trim()
        if (q.isEmpty()) return list
        val nq = T9.normalizeName(q)
        return list.filter {
            T9.normalizeName(it.label).contains(nq) ||
                it.payload.contains(q) ||
                T9.normalizeName(it.note).contains(nq)
        }
    }

    fun threads(list: List<SmsThread>, query: String): List<SmsThread> {
        val q = query.trim()
        if (q.isEmpty()) return list
        val nq = T9.normalizeName(q)
        return list.filter {
            T9.normalizeName(it.name ?: "").contains(nq) ||
                it.address.contains(q) ||
                T9.normalizeName(it.snippet).contains(nq)
        }
    }
}
