#include <jni.h>
#include <whisper.h>
#include <vector>
#include <string>
extern "C" JNIEXPORT jstring JNICALL Java_com_whispertype_Engine_transcribe(JNIEnv* e,jobject,jstring path,jshortArray audio,jstring language) {
 const char* p=e->GetStringUTFChars(path,nullptr);
 auto* ctx=whisper_init_from_file_with_params(p,whisper_context_default_params());
 e->ReleaseStringUTFChars(path,p);
 if(!ctx) return nullptr;
 int n=e->GetArrayLength(audio); std::vector<jshort> pcm(n); e->GetShortArrayRegion(audio,0,n,pcm.data());
 std::vector<float> samples(n); for(int i=0;i<n;i++) samples[i]=pcm[i]/32768.f;
 const char* lang=e->GetStringUTFChars(language,nullptr);
 auto params=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
 params.language=lang; params.n_threads=4; params.print_progress=false; params.print_realtime=false; params.print_timestamps=false; params.no_context=true; params.translate=false;
 int rc=whisper_full(ctx,params,samples.data(),n); std::string out;
 if(!rc) for(int i=0;i<whisper_full_n_segments(ctx);i++) out+=whisper_full_get_segment_text(ctx,i);
 e->ReleaseStringUTFChars(language,lang); whisper_free(ctx);
 if(rc) return nullptr;
 auto bytes=e->NewByteArray(out.size()); e->SetByteArrayRegion(bytes,0,out.size(),reinterpret_cast<const jbyte*>(out.data()));
 auto cls=e->FindClass("java/lang/String"); auto ctor=e->GetMethodID(cls,"<init>","([BLjava/lang/String;)V");
 return (jstring)e->NewObject(cls,ctor,bytes,e->NewStringUTF("UTF-8"));
}
