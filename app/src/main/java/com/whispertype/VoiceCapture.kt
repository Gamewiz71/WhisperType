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
import java.util.concurrent.Executors
object VoiceCapture {
 private val recording=AtomicBoolean(false)
 private val busy=AtomicBoolean(false)
 private val preloading=AtomicBoolean(false)
 private val preloadWorker=Executors.newSingleThreadExecutor()
 // Warm only the installed, selected model. No microphone, audio, or inference is used.
 @JvmStatic fun preload(ime:InputMethodService) {
  if(busy.get() || ime.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED ||
      !preloading.compareAndSet(false,true)) return
  val context=ime.applicationContext
  preloadWorker.execute {
   try {
    if(!busy.get()) {
     val key=context.getSharedPreferences("model_download",android.content.Context.MODE_PRIVATE).getString("selected","small") ?: "small"
     val model=File(context.filesDir,if(key=="small") "model.bin" else "model-$key.bin")
     if(model.isFile && !Engine.preload(model.absolutePath))
      android.util.Log.w("WhisperType","Could not preload selected model")
    }
   } catch(e:Throwable) {
    android.util.Log.w("WhisperType","Model preload failed",e)
   } finally {
    preloading.set(false)
   }
  }
 }
 private val main=Handler(Looper.getMainLooper())
 private var indicator: android.widget.PopupWindow? = null
 private fun hideIndicator() { indicator?.dismiss(); indicator=null }
 private fun showProcessing(ime:InputMethodService) {
  hideIndicator()
  val anchor=ime.window?.window?.decorView ?: return
  val panel=android.widget.LinearLayout(ime).apply {
   orientation=android.widget.LinearLayout.HORIZONTAL
   gravity=android.view.Gravity.CENTER_VERTICAL
   val pad=(12*resources.displayMetrics.density).toInt()
   setPadding(pad,pad,pad,pad)
   setBackgroundColor(android.graphics.Color.rgb(35,35,38))
   addView(android.widget.ProgressBar(ime),android.widget.LinearLayout.LayoutParams(pad*2,pad*2))
   addView(android.widget.TextView(ime).apply { text="  Transcribing offline…"; setTextColor(android.graphics.Color.WHITE); textSize=16f })
  }
  indicator=android.widget.PopupWindow(panel,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,false).apply { isTouchable=false; showAtLocation(anchor,android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL,0,0) }
 }
 private fun showIndicator(ime:InputMethodService) {
  hideIndicator()
  val anchor=ime.window?.window?.decorView ?: return
  val stop=android.widget.Button(ime).apply { text="● Recording — tap to stop"; setOnClickListener { toggle(ime) } }
  indicator=android.widget.PopupWindow(stop,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,android.view.ViewGroup.LayoutParams.WRAP_CONTENT,false).apply { isTouchable=true; showAtLocation(anchor,android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL,0,0) }
 }
 @JvmStatic fun toggle(ime:InputMethodService) {
  if(recording.getAndSet(false)) { runCatching { showProcessing(ime) }; return }
  if(!busy.compareAndSet(false,true)) return
  fun notice(s:String) { main.post { Toast.makeText(ime,s,Toast.LENGTH_SHORT).show() } }
  val key=ime.getSharedPreferences("model_download",android.content.Context.MODE_PRIVATE).getString("selected","small") ?: "small"
  val model=File(ime.filesDir,if(key=="small") "model.bin" else "model-$key.bin")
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
    if(n>=1600) { main.post { runCatching { showProcessing(ime) } }; val result=Engine.transcribe(model.absolutePath,audio.copyOf(n),if(key.endsWith(".en")) "en" else "auto")?.trim(); main.post { if(result.isNullOrBlank()) Toast.makeText(ime,"No speech recognized",Toast.LENGTH_SHORT).show() else if(ime.currentInputConnection===connection && ime.isInputViewShown) connection.commitText(result,1) else Toast.makeText(ime,"Text field changed; transcription not inserted",Toast.LENGTH_SHORT).show() } }
   } catch(e:Throwable) { notice(e.message ?: "Transcription failed") } finally { recording.set(false); main.post { hideIndicator(); busy.set(false) } }
  }.start()
 }
}
