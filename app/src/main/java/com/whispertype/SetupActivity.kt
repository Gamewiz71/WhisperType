package com.whispertype
import android.app.Activity
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.widget.*
import java.io.File
import java.net.URL
class SetupActivity: Activity() {
 override fun onCreate(state:Bundle?) {
  super.onCreate(state)
  val status=TextView(this)
  val button=Button(this).apply { text="Install offline Whisper model" }
  setContentView(LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(status); addView(button) })
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),1)
  val model=File(filesDir,"model.bin")
  status.text=if(model.isFile) "Model installed" else "One-time download required"
  button.setOnClickListener {
   button.isEnabled=false
   Thread {
    val tmp=File(filesDir,"model.tmp")
    try {
     val conn=URL("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q8_0.bin").openConnection()
     conn.connectTimeout=30000; conn.readTimeout=30000
     conn.getInputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
     check(tmp.length()>100000000); check(tmp.renameTo(model))
     runOnUiThread { status.text="Model installed. Return to your keyboard." }
    } catch(e:Exception) { tmp.delete(); runOnUiThread { status.text=e.message ?: "Download failed"; button.isEnabled=true } }
   }.start()
  }
 }
}
