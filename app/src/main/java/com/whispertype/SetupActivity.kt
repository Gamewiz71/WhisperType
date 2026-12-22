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
import android.widget.*
import java.io.File

class SetupActivity: Activity() {
 private lateinit var status: TextView
 private lateinit var permission: Button
 private lateinit var download: Button
 private lateinit var progress: ProgressBar
 private lateinit var cancel: Button
 private val models=listOf("tiny.en","base.en","small","base","tiny")
 private val labels=listOf("Fast — Tiny English (~42 MB)","Balanced — Base English (~78 MB)","Accurate — Small multilingual (~264 MB)","Balanced — Base multilingual (~78 MB)","Fast — Tiny multilingual (~42 MB)")
 private lateinit var selector: Button
 private val selected get()=prefs.getString("selected","small") ?: "small"
 private fun modelFor(key:String)=File(filesDir,if(key=="small") "model.bin" else "model-$key.bin")
 private val model get()=modelFor(selected)
 private val prefs get()=getSharedPreferences("model_download",MODE_PRIVATE)
 private val manager get()=getSystemService(DOWNLOAD_SERVICE) as DownloadManager
 private val handler=Handler(Looper.getMainLooper())
 private var importing=false
 private val poll=object:Runnable {
  override fun run() { inspect(); handler.postDelayed(this,1000) }
 }
 private fun refreshPermission() {
  val granted=checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
  permission.text=if(granted) "Microphone permission granted" else "Allow microphone access"
  permission.isEnabled=!granted
 }
 override fun onCreate(state:Bundle?) {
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
  selector=Button(this).apply {
   setOnClickListener {
    val choices=labels.mapIndexed { i,label -> label + if(modelFor(models[i]).isFile) " (installed)" else "" }.toTypedArray()
    android.app.AlertDialog.Builder(this@SetupActivity).setTitle("Choose offline model")
     .setSingleChoiceItems(choices,models.indexOf(selected)) { dialog,position ->
      if(!importing) {
       val old=prefs.getLong("id",-1)
       if(old>=0) manager.remove(old)
       prefs.edit().remove("id").remove("error").putString("selected",models[position]).apply()
       dialog.dismiss(); inspect()
      }
     }.setNegativeButton("Cancel",null).show()
   }
  }
  val back=Button(this).apply { text="Return to keyboard"; setOnClickListener { finish() } }
  val panel=LinearLayout(this).apply {
   orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); setPadding(pad,pad,pad,pad)
   for(v in listOf(selector,status,progress,permission,download,cancel,back)) addView(v,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
  }
  setContentView(ScrollView(this).apply { setBackgroundColor(Color.BLACK); isFillViewport=true; addView(panel) })
  refreshPermission()
 }
 override fun onResume() { super.onResume(); handler.removeCallbacks(poll); handler.post(poll) }
 override fun onPause() { handler.removeCallbacks(poll); super.onPause() }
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
  selector.isEnabled=!importing
  selector.text="Choose model: "+labels[models.indexOf(selected).coerceAtLeast(0)]
  download.text="Download "+selected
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
  importing=true; selector.isEnabled=false; cancel.visibility=View.GONE; status.text="Verifying and installing model…"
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
