#include <jni.h>
#include <whisper.h>
#include <vector>
#include <string>
#include <mutex>
#include <thread>
#include <algorithm>
static std::mutex model_mutex;
static whisper_context* cached_ctx=nullptr;
static std::string cached_path;
// Called only while model_mutex is held; both preloading and inference use one cache.
static whisper_context* get_or_load(const std::string& requested) {
 if(!cached_ctx || cached_path!=requested) {
  if(cached_ctx) whisper_free(cached_ctx);
  cached_ctx=whisper_init_from_file_with_params(requested.c_str(),whisper_context_default_params());
  cached_path=cached_ctx ? requested : "";
 }
 return cached_ctx;
}
extern "C" JNIEXPORT jboolean JNICALL Java_com_whispertype_Engine_preload(JNIEnv* e,jobject,jstring path) {
 const char* p=e->GetStringUTFChars(path,nullptr);
 if(!p) return JNI_FALSE;
 std::string requested(p);
 e->ReleaseStringUTFChars(path,p);
 std::lock_guard<std::mutex> lock(model_mutex);
 return get_or_load(requested) ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jstring JNICALL Java_com_whispertype_Engine_transcribe(JNIEnv* e,jobject,jstring path,jshortArray audio,jstring language) {
 const char* p=e->GetStringUTFChars(path,nullptr);
 if(!p) return nullptr;
 std::string requested(p);
 e->ReleaseStringUTFChars(path,p);
 std::lock_guard<std::mutex> lock(model_mutex);
 auto* ctx=get_or_load(requested);
 if(!ctx) return nullptr;
 int n=e->GetArrayLength(audio); std::vector<jshort> pcm(n); e->GetShortArrayRegion(audio,0,n,pcm.data());
 std::vector<float> samples(n); for(int i=0;i<n;i++) samples[i]=pcm[i]/32768.f;
 const char* lang=e->GetStringUTFChars(language,nullptr);
 auto params=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
 params.language=lang; params.n_threads=std::max(1u,std::min(6u,std::thread::hardware_concurrency())); params.greedy.best_of=1; params.temperature_inc=0.0f; params.print_progress=false; params.print_realtime=false; params.print_timestamps=false; params.no_context=true; params.translate=false;
 int rc=whisper_full(ctx,params,samples.data(),n); std::string out;
 if(!rc) for(int i=0;i<whisper_full_n_segments(ctx);i++) out+=whisper_full_get_segment_text(ctx,i);
 e->ReleaseStringUTFChars(language,lang);
 if(rc) return nullptr;
 auto bytes=e->NewByteArray(out.size()); e->SetByteArrayRegion(bytes,0,out.size(),reinterpret_cast<const jbyte*>(out.data()));
 auto cls=e->FindClass("java/lang/String"); auto ctor=e->GetMethodID(cls,"<init>","([BLjava/lang/String;)V");
 return (jstring)e->NewObject(cls,ctor,bytes,e->NewStringUTF("UTF-8"));
}
