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
 private var indicator: android.widget.PopupWindow? = null
 private fun hideIndicator() { indicator?.dismiss(); indicator=null }
 private fun showIndicator(ime:InputMethodService) {
  hideIndicator()
  val anchor=ime.window?.window?.decorView ?: return
  val stop=android.widget.Button(ime).apply { text="● Recording — tap to stop"; setOnClickListener { toggle(ime) } }
  indicator=android.widget.PopupWindow(stop,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,false).apply { isTouchable=true; showAtLocation(anchor,android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL,0,0) }
 }
 @JvmStatic fun toggle(ime:InputMethodService) {
  if(recording.getAndSet(false)) { hideIndicator(); return }
  if(!busy.compareAndSet(false,true)) return
  fun notice(s:String) { main.post { Toast.makeText(ime,s,Toast.LENGTH_SHORT).show() } }
  val model=File(ime.filesDir,"model.bin")
  val connection=ime.currentInputConnection
  if(connection==null) { busy.set(false); notice("Tap a text field before recording"); return }
  if(ime.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED || !model.isFile) {
   busy.set(false)
   notice(if(!model.isFile) "Install the offline Whisper model first" else "Allow microphone access first")
   ime.startActivity(android.content.Intent(ime,SetupActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
   return
  }
  recording.set(true); runCatching { showIndicator(ime) }; notice("Listening; tap microphone again to finish")
  Thread {
   try {
    val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT); check(min>0)
    val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
    val audio=ShortArray(960000); var n=0
    try { check(mic.state==AudioRecord.STATE_INITIALIZED); mic.startRecording(); while(recording.get() && n<audio.size && ime.currentInputConnection===connection && ime.isInputViewShown) { val k=mic.read(audio,n,minOf(1600,audio.size-n)); check(k>0); n+=k } } finally { recording.set(false); runCatching { mic.stop() }; mic.release() }
    if(n>=1600) { notice("Transcribing offline"); val result=Engine.transcribe(model.absolutePath,audio.copyOf(n),"auto")?.trim(); main.post { if(ime.currentInputConnection===connection && ime.isInputViewShown && !result.isNullOrBlank()) connection.commitText(result,1) } }
   } catch(e:Throwable) { notice(e.message ?: "Transcription failed") } finally { recording.set(false); busy.set(false); main.post { hideIndicator() } }
  }.start()
 }
}
