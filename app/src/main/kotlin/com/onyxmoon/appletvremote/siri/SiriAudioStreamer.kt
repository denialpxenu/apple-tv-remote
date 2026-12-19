package com.onyxmoon.appletvremote.siri

interface SiriAudioStreamer {
    fun start(
        onFrames: (frames: List<ByteArray>, rmsLevel: Float) -> Unit,
        onError: (String) -> Unit,
    )
    fun stop()
}
