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
 private val tinyWorker=Executors.newSingleThreadExecutor()
 private val tinyEngine=TinyAsrEngine()
 private val recording=AtomicBoolean(false)
 private val busy=AtomicBoolean(false)
 private val cancelled=AtomicBoolean(false)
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
     if(context.getSharedPreferences("voice_engine",android.content.Context.MODE_PRIVATE).getString("engine","whisper")=="tinyasr") {
      tinyWorker.execute { if(!busy.get()) runCatching { tinyEngine.preload(File(context.filesDir,"tinyasr-model.tzf"),File(context.filesDir,"tinyasr-vad.onnx")) } }
      return@execute
     }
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
 private var processingShown=false
 private fun hideIndicator() { indicator?.dismiss(); indicator=null; processingShown=false }
 @JvmStatic fun onKeyboardHidden() {
  cancelled.set(true)
  recording.set(false)
  hideIndicator()
 }
 private fun rounded(color:Int, radius:Float):android.graphics.drawable.GradientDrawable =
  android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius=radius }
 private fun circle(color:Int, strokeWidth:Int=0, strokeColor:Int=0):android.graphics.drawable.GradientDrawable =
  android.graphics.drawable.GradientDrawable().apply {
   shape=android.graphics.drawable.GradientDrawable.OVAL
   setColor(color)
   if(strokeWidth>0) setStroke(strokeWidth,strokeColor)
  }
 private fun showProcessing(ime:InputMethodService) {
  if(!ime.isInputViewShown || processingShown) return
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
  processingShown=true
 }
 private fun showIndicator(ime:InputMethodService) {
  hideIndicator()
  val anchor=ime.window?.window?.decorView ?: return
  fun dp(n:Int)=(n*ime.resources.displayMetrics.density+0.5f).toInt()
  val red=android.graphics.Color.rgb(255,65,65)
  val panel=android.widget.LinearLayout(ime).apply {
   orientation=android.widget.LinearLayout.VERTICAL
   gravity=android.view.Gravity.CENTER
   setPadding(dp(24),dp(16),dp(24),dp(16))
   background=rounded(android.graphics.Color.rgb(22,22,24),dp(22).toFloat())
  }
  val label=android.widget.TextView(ime).apply {
   text="Recording…"
   textSize=16f
   setTextColor(android.graphics.Color.WHITE)
   gravity=android.view.Gravity.CENTER
  }
  val stop=android.widget.Button(ime).apply {
   text=""
   contentDescription="Stop recording"
   setPadding(0,0,0,0)
   minWidth=0
   minHeight=0
   minimumWidth=0
   minimumHeight=0
   backgroundTintList=null
   background=android.graphics.drawable.LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(
    circle(android.graphics.Color.rgb(36,36,38),dp(2),red),circle(red)
   )).apply { setLayerInset(1,dp(24),dp(24),dp(24),dp(24)) }
   setOnClickListener { toggle(ime) }
  }
  val hint=android.widget.TextView(ime).apply {
   text="Tap to stop recording"
   textSize=14f
   setTextColor(android.graphics.Color.rgb(187,187,187))
   gravity=android.view.Gravity.CENTER
  }
  panel.addView(label,android.widget.LinearLayout.LayoutParams(-2,-2))
  panel.addView(stop,android.widget.LinearLayout.LayoutParams(dp(88),dp(88)).apply { topMargin=dp(12); bottomMargin=dp(12) })
  panel.addView(hint,android.widget.LinearLayout.LayoutParams(-2,-2))
  indicator=android.widget.PopupWindow(panel,-2,-2,false).apply {
   setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
   isTouchable=true
   isOutsideTouchable=false
   elevation=dp(8).toFloat()
   if(android.os.Build.VERSION.SDK_INT>=29) {
    setIsLaidOutInScreen(true)
    setIsClippedToScreen(true)
   }
   showAtLocation(anchor,android.view.Gravity.CENTER,0,0)
  }
 }
 @JvmStatic fun toggle(ime:InputMethodService) {
  if(recording.getAndSet(false)) { runCatching { showProcessing(ime) }; return }
  if(!busy.compareAndSet(false,true)) return
  fun notice(s:String) { main.post { Toast.makeText(ime,s,Toast.LENGTH_SHORT).show() } }
  val key=ime.getSharedPreferences("model_download",android.content.Context.MODE_PRIVATE).getString("selected","small") ?: "small"
  val model=File(ime.filesDir,if(key=="small") "model.bin" else "model-$key.bin")
  val tinyPrefs=ime.getSharedPreferences("voice_engine",android.content.Context.MODE_PRIVATE)
  val requestedTiny=tinyPrefs.getString("engine","whisper")=="tinyasr"
  val mode=tinyPrefs.getString("tinyasr_mode","live_correct") ?: "live_correct"
  val pack=File(ime.filesDir,"tinyasr-model.tzf")
  val vad=File(ime.filesDir,"tinyasr-vad.onnx")
  val useTiny=requestedTiny
  val connection=ime.currentInputConnection
  if(connection==null) { busy.set(false); notice("Tap a text field before recording"); return }
  if(ime.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED || (if(useTiny) !pack.isFile || !vad.isFile else !model.isFile)) {
   busy.set(false)
   notice("Install the selected offline model and allow microphone access")
   ime.startActivity(android.content.Intent(ime,SetupActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
   return
  }
  cancelled.set(false); recording.set(true); runCatching { showIndicator(ime) }; if(indicator?.isShowing!=true) notice("Listening; tap microphone again to finish")
  val task=Runnable {
   var composing=false
   var completed=false
   var lastLive=""
   var liveSupported=true
   fun replaceLive(value:String):Boolean {
    if(!liveSupported) return false
    if(lastLive.isNotEmpty()) {
     val before=connection.getTextBeforeCursor(lastLive.length,0)?.toString()
     if(before!=lastLive) { liveSupported=false; cancelled.set(true); recording.set(false); notice("Text changed; recording stopped"); return false }
    }
    connection.beginBatchEdit()
    try {
     connection.finishComposingText()
     if(lastLive.isNotEmpty() && !connection.deleteSurroundingText(lastLive.length,0)) { liveSupported=false; cancelled.set(true); recording.set(false); return false }
     if(value.isNotEmpty() && !connection.commitText(value,1)) { liveSupported=false; cancelled.set(true); recording.set(false); return false }
     lastLive=value
     return true
    } finally { connection.endBatchEdit() }
   }
   try {
    if(useTiny) { tinyEngine.preload(pack,vad); if(mode!="standard") tinyEngine.begin() }
    val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT); check(min>0)
    val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
    val audio=ShortArray(960000); var n=0
    val queue=java.util.concurrent.ArrayBlockingQueue<ShortArray>(600)
    val captureError=java.util.concurrent.atomic.AtomicReference<Throwable?>()
    val captureDone=AtomicBoolean(false)
    val capture=Thread {
     try {
      check(mic.state==AudioRecord.STATE_INITIALIZED)
      mic.startRecording()
      while(recording.get() && n<audio.size && ime.currentInputConnection===connection && ime.isInputViewShown) {
       val k=mic.read(audio,n,minOf(1600,audio.size-n)); check(k>0)
       if(useTiny && mode!="standard") check(queue.offer(audio.copyOfRange(n,n+k))) { "Audio queue full" }
       n+=k
      }
     } catch(e:Throwable) { captureError.set(e) }
     finally { recording.set(false); runCatching { mic.stop() }; mic.release(); captureDone.set(true) }
    }
    capture.start()
    try {
     while(!captureDone.get() || queue.isNotEmpty()) {
      val chunk=queue.poll(100,java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
      if(useTiny) {
       val live=tinyEngine.push(chunk,0,chunk.size)
       main.post { if(ime.currentInputConnection===connection && ime.isInputViewShown && !cancelled.get() && live!=lastLive && (live.isNotBlank() || composing)) { if(replaceLive(live)) composing=true } }
      }
     }
    } finally { recording.set(false); capture.join() }
    captureError.get()?.let { throw it }
    if(!cancelled.get() && n>=1600 && ime.currentInputConnection===connection && ime.isInputViewShown) { main.post { if(ime.currentInputConnection===connection && ime.isInputViewShown) runCatching { showProcessing(ime) } }; fun whisper()=Engine.transcribe(model.absolutePath,audio.copyOf(n),if(key.endsWith(".en")) "en" else "auto")?.trim()
     val result=if(useTiny) { val live=if(mode!="standard") tinyEngine.finish() else ""; if(mode=="live") live else tinyEngine.transcribe(audio,n).ifBlank { live } } else whisper(); main.post { if(result.isNullOrBlank()) Toast.makeText(ime,"No speech recognized",Toast.LENGTH_SHORT).show() else if(!cancelled.get() && ime.currentInputConnection===connection && ime.isInputViewShown) { completed=if(useTiny && mode!="standard") replaceLive(result) else connection.commitText(result,1) } else Toast.makeText(ime,"Text field changed; transcription not inserted",Toast.LENGTH_SHORT).show() } }
   } catch(e:Throwable) { notice(e.message ?: "Transcription failed") } finally { if(useTiny) runCatching { tinyEngine.cancel() }; recording.set(false); main.post { if(composing && !completed && ime.currentInputConnection===connection) connection.finishComposingText(); hideIndicator(); busy.set(false) } }
  }
  if(useTiny) tinyWorker.execute(task) else Thread(task).start()
 }
}
