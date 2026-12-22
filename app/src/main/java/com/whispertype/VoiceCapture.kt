package com.whispertype
import android.Manifest
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.media.*
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
object VoiceCapture {
 private val recording=AtomicBoolean(false)
 private val busy=AtomicBoolean(false)
 private val main=Handler(Looper.getMainLooper())
 @JvmStatic fun toggle(ime:InputMethodService) {
  if(recording.getAndSet(false)) return
  if(!busy.compareAndSet(false,true)) return
  fun notice(s:String) { main.post { Toast.makeText(ime,s,Toast.LENGTH_SHORT).show() } }
  val model=File(ime.filesDir,"model.bin")
  val connection=ime.currentInputConnection
  if(ime.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED || !model.isFile || connection==null) { busy.set(false); ime.startActivity(android.content.Intent(ime,SetupActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return }
  recording.set(true); notice("Listening; tap microphone again to finish")
  Thread {
   try {
    val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT); check(min>0)
    val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
    val audio=ShortArray(960000); var n=0
    try { check(mic.state==AudioRecord.STATE_INITIALIZED); mic.startRecording(); while(recording.get() && n<audio.size && ime.currentInputConnection===connection && ime.isInputViewShown) { val k=mic.read(audio,n,minOf(1600,audio.size-n)); check(k>0); n+=k } } finally { recording.set(false); runCatching { mic.stop() }; mic.release() }
    if(n>=1600) { notice("Transcribing offline"); val result=Engine.transcribe(model.absolutePath,audio.copyOf(n),"auto")?.trim(); main.post { if(ime.currentInputConnection===connection && ime.isInputViewShown && !result.isNullOrBlank()) connection.commitText(result,1) } }
   } catch(e:Throwable) { notice(e.message ?: "Transcription failed") } finally { recording.set(false); busy.set(false) }
  }.start()
 }
}
