package com.whispertype
object Engine {
 init { System.loadLibrary("whispertype") }
 external fun transcribe(path: String, audio: ShortArray, language: String): String?
}
