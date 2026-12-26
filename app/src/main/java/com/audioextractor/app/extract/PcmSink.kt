package com.audioextractor.app.extract

import java.io.Closeable

/** Receives interleaved 16-bit audio and writes it to a file in some format. */
interface PcmSink : Closeable {
    val channels: Int

    fun write(samples: ShortArray, frames: Int)

    /** Writes whatever can only be known once all audio has arrived. */
    fun finish()
}
