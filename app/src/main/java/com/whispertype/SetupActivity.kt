package com.whispertype
import android.app.Activity
import android.app.DownloadManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.*
import java.io.File

class SetupActivity: Activity() {
 private lateinit var tinyStatus: TextView
 private lateinit var tinyDownload: Button
 private lateinit var tinyProgress: ProgressBar
 private val tinyPrefs get()=getSharedPreferences("tiny_download",MODE_PRIVATE)
 private lateinit var tinyCancel: Button
 private var tinyImporting=false
 private var tinyLastBytes=0L
 private var tinyLastTime=0L
 private var tinyRate=0.0
 private val tinyNames=listOf("en-ru-uk.tzf.gz","silero_vad.onnx.gz")
 private fun downloadTiny() {
  if(tinyImporting || tinyPrefs.getLong("id0",-1)>=0) return
  val root="https://raw.githubusercontent.com/dkaraush/tinyasr/e034289132667fa8e87dd8d474a4dc59d447b2dc/models/"
  val ids=mutableListOf<Long>()
  try {
   for(name in tinyNames) ids.add(manager.enqueue(DownloadManager.Request(Uri.parse(root+name))
    .setTitle("WhisperType: "+name).setAllowedOverMetered(true).setAllowedOverRoaming(false)
    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)))
   tinyPrefs.edit().putLong("id0",ids[0]).putLong("id1",ids[1]).apply()
   tinyLastTime=0; tinyRate=0.0; inspectTiny()
  } catch(e:Exception) { ids.forEach { manager.remove(it) }; tinyStatus.text="Download failed: "+e.message }
 }
 private fun cancelTiny() {
  if(tinyImporting) return
  for(i in 0..1) { val id=tinyPrefs.getLong("id"+i,-1); if(id>=0) manager.remove(id) }
  tinyPrefs.edit().clear().apply()
  tinyProgress.visibility=View.GONE; tinyCancel.visibility=View.GONE; tinyDownload.isEnabled=true
  tinyStatus.text="Download cancelled. Tap download to retry."
 }
 private fun inspectTiny() {
  if(tinyImporting) return
  val ids=(0..1).map { tinyPrefs.getLong("id"+it,-1) }
  if(ids.any { it<0 }) return
  tinyDownload.isEnabled=false; tinyCancel.visibility=View.VISIBLE; tinyProgress.visibility=View.VISIBLE
  try {
   var bytes=0L; var total=0L; var known=true; var complete=true; var paused=false
   for(id in ids) manager.query(DownloadManager.Query().setFilterById(id)).use { c ->
    check(c.moveToFirst()) { "Download missing" }
    fun num(key:String)=c.getLong(c.getColumnIndexOrThrow(key))
    val state=num(DownloadManager.COLUMN_STATUS).toInt()
    check(state!=DownloadManager.STATUS_FAILED) { "Android download error "+num(DownloadManager.COLUMN_REASON) }
    complete=complete && state==DownloadManager.STATUS_SUCCESSFUL
    paused=paused || state==DownloadManager.STATUS_PAUSED
    bytes+=num(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR).coerceAtLeast(0)
    val size=num(DownloadManager.COLUMN_TOTAL_SIZE_BYTES); if(size<=0) known=false else total+=size
   }
   val now=android.os.SystemClock.elapsedRealtime()
   if(tinyLastTime>0 && now>tinyLastTime) { val rate=(bytes-tinyLastBytes).coerceAtLeast(0)*1000.0/(now-tinyLastTime); tinyRate=if(tinyRate==0.0) rate else tinyRate*0.7+rate*0.3 }
   tinyLastTime=now; tinyLastBytes=bytes
   tinyProgress.isIndeterminate=!known
   if(known && total>0) tinyProgress.progress=(bytes*100/total).coerceIn(0,100).toInt()
   val eta=if(known && tinyRate>0) " · "+((total-bytes).coerceAtLeast(0)/tinyRate).toLong()+"s left" else ""
   tinyStatus.text=(if(paused) "Paused; Android will resume" else "Downloading TinyASR")+"\n"+(bytes/1048576)+" MB · "+String.format(java.util.Locale.US,"%.2f MB/s",tinyRate/1048576)+eta
   if(complete) installTiny(ids)
  } catch(e:Exception) { cancelTiny(); tinyStatus.text="Download failed: "+e.message }
 }
 private fun installTiny(ids:List<Long>) {
  tinyImporting=true; tinyCancel.visibility=View.GONE; tinyStatus.text="Verifying model files…"
  Thread {
   val temps=mutableListOf<File>()
   try {
    for((index,id) in ids.withIndex()) {
     val tmp=File.createTempFile("tiny-download-", ".tmp",filesDir); temps.add(tmp)
     manager.openDownloadedFile(id).use { fd -> java.io.FileInputStream(fd.fileDescriptor).use { raw ->
      val digest=java.security.MessageDigest.getInstance("SHA-256")
      val checked=java.security.DigestInputStream(raw,digest)
      java.util.zip.GZIPInputStream(checked).use { input -> tmp.outputStream().use { output -> input.copyTo(output) } }
      val actual=digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
      val expected=assets.open("tinyasr-sha256.txt").bufferedReader().use { it.readLines()[index].trim() }
      check(actual==expected) { "Model checksum mismatch" }
     } }
     check(tmp.length()>1024) { "Incomplete model" }
    }
    TinyAsrEngine().use { it.preload(temps[0],temps[1]) }
    check(temps[0].renameTo(File(filesDir,"tinyasr-model.tzf")))
    check(temps[1].renameTo(File(filesDir,"tinyasr-vad.onnx")))
    ids.forEach { manager.remove(it) }; tinyPrefs.edit().clear().apply()
    runOnUiThread { tinyStatus.text="TinyASR installed and verified. Select your engine above."; tinyProgress.progress=100 }
   } catch(e:Throwable) { runOnUiThread { tinyImporting=false; cancelTiny(); tinyStatus.text="Installation failed: "+e.message } }
   finally { temps.forEach { it.delete() }; runOnUiThread { tinyImporting=false; tinyDownload.isEnabled=true; tinyProgress.isIndeterminate=false } }
  }.start()
 }
 private lateinit var status: TextView
 private fun tinyReady()=File(filesDir,"tinyasr-model.tzf").isFile && File(filesDir,"tinyasr-vad.onnx").isFile
 private fun importTiny(request:Int) {
  startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
   addCategory(android.content.Intent.CATEGORY_OPENABLE); type="*/*"
  },request)
 }
 override fun onActivityResult(requestCode:Int,resultCode:Int,data:android.content.Intent?) {
  super.onActivityResult(requestCode,resultCode,data)
  if(requestCode !in 81..82 || resultCode!=RESULT_OK) return
  val uri=data?.data ?: return
  val target=File(filesDir,if(requestCode==81) "tinyasr-model.tzf" else "tinyasr-vad.onnx")
  tinyStatus.text="Importing model file…"
  Thread {
   val tmp=File.createTempFile("tinyasr-import-", ".tmp",filesDir)
   try {
    contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { output -> input.copyTo(output) } } ?: error("Cannot open file")
    check(tmp.length()>1024) { "Model file is incomplete" }
    if(requestCode==81) {
     val header=ByteArray(3)
     tmp.inputStream().use { check(it.read(header)==3 && String(header,Charsets.US_ASCII)=="TZF") { "Expected an uncompressed TZF model" } }
    }
    check(tmp.renameTo(target)) { "Cannot install file" }
    runOnUiThread { tinyStatus.text=if(tinyReady()) "TinyASR files imported; ready for recognition testing" else "Import the remaining TinyASR file" }
   } catch(e:Exception) { runOnUiThread { tinyStatus.text="Import failed: "+e.message } }
   finally { tmp.delete() }
  }.start()
 }
 private lateinit var permission: Button
 private lateinit var download: Button
 private lateinit var progress: ProgressBar
 private lateinit var cancel: Button
 private val models=listOf("tiny.en","base.en","small","base","tiny")
 private val labels=listOf("Fast — Tiny English (~42 MB)","Balanced — Base English (~78 MB)","Accurate — Small multilingual (~264 MB)","Balanced — Base multilingual (~78 MB)","Fast — Tiny multilingual (~42 MB)")
 private lateinit var modelChoices: RadioGroup
 private val modelButtons = mutableListOf<RadioButton>()
 private val selected get()=prefs.getString("selected","small")?.takeIf { it in models } ?: "small"
 private fun modelFor(key:String)=File(filesDir,if(key=="small") "model.bin" else "model-$key.bin")
 private val model get()=modelFor(selected)
 private val prefs get()=getSharedPreferences("model_download",MODE_PRIVATE)
 private val manager get()=getSystemService(DOWNLOAD_SERVICE) as DownloadManager
 private val handler=Handler(Looper.getMainLooper())
 private var importing=false
 private val poll=object:Runnable {
  override fun run() { inspect(); inspectTiny(); handler.postDelayed(this,1000) }
 }
 private fun refreshPermission() {
  val granted=checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
  permission.text=if(granted) "Microphone permission granted" else "Allow microphone access"
  permission.isEnabled=!granted
 }
 override fun onCreate(state:Bundle?) {
  setTheme(android.R.style.Theme_Material_NoActionBar)
  super.onCreate(state)
  val pad=(20*resources.displayMetrics.density).toInt()
  status=TextView(this).apply { textSize=18f; setTextColor(Color.WHITE); setPadding(0,pad,0,pad) }
  permission=Button(this).apply { setOnClickListener { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),1) } }
  download=Button(this).apply { text="Install offline Whisper model"; setOnClickListener { startDownload() } }
  progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max=1000; visibility=View.GONE }
  cancel=Button(this).apply { text="Cancel download"; visibility=View.GONE; setOnClickListener {
   val id=prefs.getLong("id",-1)
   if(id>=0) manager.remove(id)
   prefs.edit().remove("id").apply()
   inspect()
  } }
  val title=TextView(this).apply { text="Offline voice models"; textSize=24f; setTextColor(Color.WHITE); setPadding(0,0,0,pad/2) }
  val subtitle=TextView(this).apply { text="Choose a model below, then download it. Smaller models usually transcribe faster."; textSize=15f; setTextColor(0xffcccccc.toInt()); setPadding(0,0,0,pad/2) }
  modelChoices=RadioGroup(this).apply { orientation=RadioGroup.VERTICAL }
  for (index in models.indices) {
   val radio=RadioButton(this).apply {
    id=View.generateViewId()
    textSize=16f
    setTextColor(Color.WHITE)
    minHeight=(48*resources.displayMetrics.density).toInt()
    setPadding(0,pad/4,0,pad/4)
    setOnClickListener { chooseModel(models[index]) }
   }
   modelButtons.add(radio)
   modelChoices.addView(radio, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
  }
  val engineTitle=TextView(this).apply { text="Recognition engine"; textSize=20f; setTextColor(Color.WHITE) }
  val engineChoices=RadioGroup(this).apply { orientation=RadioGroup.VERTICAL }
  val voicePrefs=getSharedPreferences("voice_engine",MODE_PRIVATE)
  for ((key,label) in listOf("whisper" to "Whisper (available)", "tinyasr" to "TinyASR (experimental)")) {
   val option=RadioButton(this).apply { id=View.generateViewId(); text=label; setTextColor(Color.WHITE); setOnClickListener { voicePrefs.edit().putString("engine",key).apply() } }
   engineChoices.addView(option)
   if(key==voicePrefs.getString("engine","whisper")) engineChoices.check(option.id)
  }
  tinyStatus=TextView(this).apply { text=if(tinyReady()) "TinyASR files imported" else "Download the offline TinyASR model and voice detector"; setTextColor(Color.WHITE) }
  tinyDownload=Button(this).apply { text=if(tinyReady()) "Reinstall TinyASR model" else "Download TinyASR model"; setOnClickListener { downloadTiny() } }
  tinyProgress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max=100; visibility=View.GONE }
  tinyCancel=Button(this).apply { text="Cancel TinyASR download"; visibility=View.GONE; setOnClickListener { cancelTiny() } }
  val importPack=Button(this).apply { text="Import TinyASR model (.tzf)"; setOnClickListener { importTiny(81) } }
  val importVad=Button(this).apply { text="Import Silero VAD (.onnx)"; setOnClickListener { importTiny(82) } }
  val modeTitle=TextView(this).apply { text="TinyASR transcription mode"; textSize=20f; setTextColor(Color.WHITE) }
  val modeChoices=RadioGroup(this).apply { orientation=RadioGroup.VERTICAL }
  for ((key,label) in listOf("live" to "Live", "live_correct" to "Live + correction", "standard" to "Standard (after recording)")) {
   val option=RadioButton(this).apply {
    id=View.generateViewId(); text=label; setTextColor(Color.WHITE)
    setOnClickListener { voicePrefs.edit().putString("tinyasr_mode",key).apply() }
   }
   modeChoices.addView(option)
   if(voicePrefs.getString("tinyasr_mode","live_correct")==key) modeChoices.check(option.id)
  }
  val modeNote=TextView(this).apply { text="TinyASR supports all three modes. Whisper uses standard transcription. Download TinyASR before recording."; setTextColor(0xffcccccc.toInt()); textSize=14f }
  val back=Button(this).apply { text="Return to keyboard"; setOnClickListener { finish() } }
  val panel=LinearLayout(this).apply {
   orientation=LinearLayout.VERTICAL; setBackgroundColor(0xff1c1c1e.toInt()); setPadding(pad,pad,pad,pad)
   for(v in listOf(title,engineTitle,engineChoices,tinyStatus,tinyDownload,tinyProgress,tinyCancel,modeTitle,modeChoices,modeNote,subtitle,modelChoices,download,status,progress,cancel,permission,back)) addView(v,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
  }
  val scroll=ScrollView(this).apply { setBackgroundColor(0xff1c1c1e.toInt()); isFillViewport=true; addView(panel) }
  ViewCompat.setOnApplyWindowInsetsListener(scroll) { view,insets ->
   val bars=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
   view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
   insets
  }
  setContentView(scroll)
  ViewCompat.requestApplyInsets(scroll)
  refreshPermission()
  inspect()
 }
 override fun onResume() { super.onResume(); handler.removeCallbacks(poll); handler.post(poll) }
 override fun onPause() { handler.removeCallbacks(poll); super.onPause() }
 private fun chooseModel(key:String) {
  if (importing || key==selected) { inspect(); return }
  val id=prefs.getLong("id",-1)
  fun select() {
   if(id>=0) manager.remove(id)
   prefs.edit().remove("id").remove("error").putString("selected",key).apply()
   inspect()
  }
  if(id>=0) {
   modelChoices.check(modelButtons[models.indexOf(selected)].id)
   android.app.AlertDialog.Builder(this).setTitle("Switch models?")
    .setMessage("This will cancel the current download. Installed models will be kept.")
    .setPositiveButton("Switch") { _,_ -> if(!importing) select() }
    .setNegativeButton("Keep downloading",null).show()
  } else select()
 }
 private fun startDownload() {
  try {
   val request=DownloadManager.Request(Uri.parse("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-${selected}-q8_0.bin"))
    .setTitle("WhisperType offline model")
    .setDescription("Downloading speech recognition model")
    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
    .setAllowedOverMetered(true)
    .setAllowedOverRoaming(false)
   val id=manager.enqueue(request)
   prefs.edit().putLong("id",id).putString("download_model",selected).remove("error").apply()
   inspect()
  } catch(e:Exception) { prefs.edit().putString("error","Unable to start: "+e.message).apply(); inspect() }
 }
 private fun inspect() {
  if(importing) return
  val id=prefs.getLong("id",-1)
  for(i in models.indices) {
   modelButtons[i].text=labels[i]+if(modelFor(models[i]).isFile) " — installed" else ""
   modelButtons[i].isEnabled=!importing
  }
  modelChoices.check(modelButtons[models.indexOf(selected)].id)
  download.text=if(model.isFile) "Selected model installed" else "Download "+selected
  if(id>=0 && model.isFile && prefs.getString("download_model",selected)==selected) {
   manager.remove(id); prefs.edit().remove("id").apply(); inspect(); return
  }
  if(id<0) {
   status.text=if(model.isFile) "$selected installed and selected. Return to your keyboard." else prefs.getString("error","One-time offline model download required.")
   progress.visibility=View.GONE; cancel.visibility=View.GONE; download.isEnabled=!model.isFile
   return
  }
  try {
   manager.query(DownloadManager.Query().setFilterById(id)).use { c ->
    if(!c.moveToFirst()) { fail(id,"Download no longer exists. Tap to retry."); return }
    fun number(name:String)=c.getLong(c.getColumnIndexOrThrow(name))
    val state=number(DownloadManager.COLUMN_STATUS).toInt()
    val reason=number(DownloadManager.COLUMN_REASON).toInt()
    val bytes=number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
    val total=number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
    progress.visibility=View.VISIBLE; cancel.visibility=View.VISIBLE; download.isEnabled=false
    progress.isIndeterminate=total<=0
    if(total>0) progress.progress=(bytes*1000/total).coerceIn(0,1000).toInt()
    val detail=if(total>0) "${progress.progress/10}% — ${bytes/1048576} / ${total/1048576} MB" else "${bytes/1048576} MB downloaded"
    status.text=when(state) {
     DownloadManager.STATUS_PENDING -> "Waiting for download to start…"
     DownloadManager.STATUS_PAUSED -> "Download paused (reason $reason). Android will retry.\n$detail"
     DownloadManager.STATUS_RUNNING -> "Downloading offline model\n$detail"
     else -> detail
    }
    when(state) {
     DownloadManager.STATUS_FAILED -> fail(id,"Download failed (Android error $reason). Tap to retry.")
     DownloadManager.STATUS_SUCCESSFUL -> install(id,total)
    }
   }
  } catch(e:Exception) { status.text="Cannot read download status: "+e.message }
 }
 private fun fail(id:Long,message:String) {
  manager.remove(id); prefs.edit().remove("id").putString("error",message).apply(); inspect()
 }
 private fun install(id:Long,total:Long) {
  val key=prefs.getString("download_model",selected) ?: selected
  val target=modelFor(key)
  importing=true; modelButtons.forEach { it.isEnabled=false }; cancel.visibility=View.GONE; status.text="Verifying and installing model…"
  Thread {
   val tmp=File(filesDir,"model-$key.tmp")
   try {
    manager.openDownloadedFile(id).use { fd ->
     java.io.FileInputStream(fd.fileDescriptor).use { input -> tmp.outputStream().use { output -> input.copyTo(output) } }
    }
    check(tmp.length()>30000000 && (total<=0 || tmp.length()==total)) { "Incomplete model file" }
    java.io.DataInputStream(tmp.inputStream()).use { check(it.readInt()==0x6c6d6767) { "Invalid Whisper model header" } }
    check(tmp.renameTo(target)) { "Unable to install model" }
    manager.remove(id); prefs.edit().remove("id").remove("error").apply()
    runOnUiThread { importing=false; inspect() }
   } catch(e:Exception) {
    tmp.delete()
    runOnUiThread { importing=false; fail(id,"Installation failed: "+e.message) }
   }
  }.start()
 }
 override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<String>, grantResults:IntArray) {
  super.onRequestPermissionsResult(requestCode,permissions,grantResults); refreshPermission()
 }
}
