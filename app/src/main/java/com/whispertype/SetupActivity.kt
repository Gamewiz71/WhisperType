package com.whispertype
import android.app.Activity
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.view.ViewGroup
import android.widget.*
import java.io.File
import java.net.URL
class SetupActivity: Activity() {
 private lateinit var status: TextView
 private lateinit var permission: Button
 private lateinit var download: Button
 private val model get()=File(filesDir,"model.bin")
 private fun refresh() {
  val granted=checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
  permission.text=if(granted) "Microphone permission granted" else "Allow microphone access"
  permission.isEnabled=!granted
  status.text=if(model.isFile) "Whisper model installed. Return to your keyboard." else "One-time offline model download required."
  download.isEnabled=!model.isFile
 }
 override fun onCreate(state:Bundle?) {
  super.onCreate(state)
  val pad=(20*resources.displayMetrics.density).toInt()
  status=TextView(this).apply { textSize=18f; setTextColor(Color.WHITE); setPadding(0,pad,0,pad) }
  permission=Button(this).apply { setOnClickListener { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),1) } }
  download=Button(this).apply { text="Install offline Whisper model" }
  val back=Button(this).apply { text="Return to keyboard"; setOnClickListener { finish() } }
  val panel=LinearLayout(this).apply {
   orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); setPadding(pad,pad,pad,pad)
   for(v in listOf(status,permission,download,back)) addView(v,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT))
  }
  setContentView(ScrollView(this).apply { setBackgroundColor(Color.BLACK); isFillViewport=true; addView(panel) })
  refresh()
  download.setOnClickListener {
   download.isEnabled=false; permission.isEnabled=false; status.text="Downloading Whisper model…"
   Thread {
    val tmp=File(filesDir,"model.tmp")
    try {
     val conn=URL("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q8_0.bin").openConnection()
     conn.connectTimeout=30000; conn.readTimeout=30000
     conn.getInputStream().use { input -> tmp.outputStream().use { output -> val buffer=ByteArray(65536); var total=0L; var last=0L; while(true) { val n=input.read(buffer); if(n<0) break; output.write(buffer,0,n); total+=n; if(total-last>=1048576) { last=total; val mb=total/1048576; runOnUiThread { status.text="Downloading: $mb MB" } } } } }
     check(tmp.length()>100000000); check(tmp.renameTo(model))
     runOnUiThread { refresh() }
    } catch(e:Exception) { tmp.delete(); runOnUiThread { refresh(); status.text=e.message ?: "Download failed. Tap to retry." } }
   }.start()
  }
 }
 override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<String>, grantResults:IntArray) {
  super.onRequestPermissionsResult(requestCode,permissions,grantResults)
  refresh()
 }
}
