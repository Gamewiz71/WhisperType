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
 private var processingShown=false
 private fun hideIndicator() { indicator?.dismiss(); indicator=null; processingShown=false }
 @JvmStatic fun onKeyboardHidden() {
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
  val connection=ime.currentInputConnection
  if(connection==null) { busy.set(false); notice("Tap a text field before recording"); return }
  if(ime.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED || !model.isFile) {
   busy.set(false)
   notice(if(!model.isFile) "Install the offline Whisper model first" else "Allow microphone access first")
   ime.startActivity(android.content.Intent(ime,SetupActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
   return
  }
  recording.set(true); runCatching { showIndicator(ime) }; if(indicator?.isShowing!=true) notice("Listening; tap microphone again to finish")
  Thread {
   try {
    val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT); check(min>0)
    val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
    val audio=ShortArray(960000); var n=0
    try { check(mic.state==AudioRecord.STATE_INITIALIZED); mic.startRecording(); while(recording.get() && n<audio.size && ime.currentInputConnection===connection && ime.isInputViewShown) { val k=mic.read(audio,n,minOf(1600,audio.size-n)); check(k>0); n+=k } } finally { recording.set(false); runCatching { mic.stop() }; mic.release() }
    if(n>=1600) { main.post { if(ime.currentInputConnection===connection && ime.isInputViewShown) runCatching { showProcessing(ime) } }; val result=Engine.transcribe(model.absolutePath,audio.copyOf(n),if(key.endsWith(".en")) "en" else "auto")?.trim(); main.post { if(result.isNullOrBlank()) Toast.makeText(ime,"No speech recognized",Toast.LENGTH_SHORT).show() else if(ime.currentInputConnection===connection && ime.isInputViewShown) connection.commitText(result,1) else Toast.makeText(ime,"Text field changed; transcription not inserted",Toast.LENGTH_SHORT).show() } }
   } catch(e:Throwable) { notice(e.message ?: "Transcription failed") } finally { recording.set(false); main.post { hideIndicator(); busy.set(false) } }
  }.start()
 }
}
