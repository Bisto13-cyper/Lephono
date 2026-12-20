package com.lephono.bisto.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * A small hand-written store. Room would be the usual choice, but it brings KSP into
 * every build; on a one-core builder that is minutes of build time for five tables.
 * The schema below is the one in the architecture document, minus what this build
 * does not use yet.
 */
class Db(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE style(
                 lookup_key TEXT PRIMARY KEY,
                 colour INTEGER NOT NULL DEFAULT 0,
                 ring_mode INTEGER NOT NULL DEFAULT 0,
                 line_sub_id INTEGER NOT NULL DEFAULT -1,
                 note TEXT NOT NULL DEFAULT ''
               )"""
        )
        db.execSQL(
            """CREATE TABLE grp(
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 title TEXT NOT NULL,
                 colour INTEGER NOT NULL DEFAULT 0,
                 image TEXT
               )"""
        )
        db.execSQL(
            """CREATE TABLE grp_member(
                 group_id INTEGER NOT NULL,
                 lookup_key TEXT NOT NULL,
                 PRIMARY KEY(group_id, lookup_key)
               )"""
        )
        db.execSQL(
            """CREATE TABLE codes(
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 label TEXT NOT NULL,
                 kind INTEGER NOT NULL DEFAULT 0,
                 payload BLOB NOT NULL,
                 payload_iv BLOB NOT NULL,
                 note BLOB,
                 note_iv BLOB,
                 created INTEGER NOT NULL,
                 last_used INTEGER NOT NULL DEFAULT 0,
                 uses INTEGER NOT NULL DEFAULT 0
               )"""
        )
        db.execSQL("CREATE TABLE prefs(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL(
            """CREATE TABLE blocked(
                 number TEXT PRIMARY KEY,
                 added INTEGER NOT NULL DEFAULT 0
               )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // No destructive migration: every version bump adds its own statements here.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE grp ADD COLUMN image TEXT")
        }
        if (oldVersion < 3) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS blocked(
                     number TEXT PRIMARY KEY,
                     added INTEGER NOT NULL DEFAULT 0
                   )"""
            )
        }
    }

    companion object {
        private const val NAME = "lephono.db"
        private const val VERSION = 3
    }
}
