package com.example.data

import com.squareup.moshi.Moshi

/** Shared Moshi instance so repositories reuse generated adapters and caches. */
object AppJson {
    val moshi: Moshi = Moshi.Builder().build()
}
