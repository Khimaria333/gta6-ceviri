// SPDX-License-Identifier: AGPL-3.0-only
// Vays Siti: polis telsizi için konuşma tanıma (whisper.cpp, yalnız işlemci). Model telefona bir kez indirilir.
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include "whisper.h"

#define JNI_FCN(name) Java_com_couchsubs_mobile_radio_WhisperBridge_##name
#define TAG "VaysWhisper"

static void quiet_log(enum ggml_log_level level, const char *text, void *user)
{
	(void)user;
	if(level >= GGML_LOG_LEVEL_WARN)
		__android_log_write(ANDROID_LOG_WARN, TAG, text);
}

JNIEXPORT jlong JNICALL JNI_FCN(open)(JNIEnv *env, jclass cls, jstring model)
{
	(void)cls;
	whisper_log_set(quiet_log, NULL);
	const char *path = (*env)->GetStringUTFChars(env, model, NULL);
	struct whisper_context_params params = whisper_context_default_params();
	params.use_gpu = false;
	struct whisper_context *ctx = whisper_init_from_file_with_params(path, params);
	(*env)->ReleaseStringUTFChars(env, model, path);
	return (jlong)(intptr_t)ctx;
}

JNIEXPORT void JNICALL JNI_FCN(close)(JNIEnv *env, jclass cls, jlong ptr)
{
	(void)env; (void)cls;
	if(ptr)
		whisper_free((struct whisper_context *)(intptr_t)ptr);
}

/* 16 kHz tek kanal float PCM'i yazıya çevirir; bölümler satır satır döner (boşsa ""). */
JNIEXPORT jstring JNICALL JNI_FCN(transcribe)(JNIEnv *env, jclass cls, jlong ptr, jfloatArray samples, jint threads,
		jstring prompt)
{
	(void)cls;
	struct whisper_context *ctx = (struct whisper_context *)(intptr_t)ptr;
	if(!ctx)
		return NULL;
	jsize count = (*env)->GetArrayLength(env, samples);
	float *pcm = malloc(sizeof(float) * (size_t)count);
	if(!pcm)
		return NULL;
	(*env)->GetFloatArrayRegion(env, samples, 0, count, pcm);
	const char *hint = prompt ? (*env)->GetStringUTFChars(env, prompt, NULL) : NULL;

	struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
	params.n_threads = threads;
	params.language = "en";
	params.detect_language = false;
	params.translate = false;
	params.no_context = true;
	params.no_timestamps = true;
	params.single_segment = false;
	params.print_special = false;
	params.print_progress = false;
	params.print_realtime = false;
	params.print_timestamps = false;
	params.suppress_blank = true;
	params.suppress_nst = true;
	params.temperature_inc = 0.0f; /* geri dönüşlü tekrar çözme yok: gecikme sabit kalsın */
	params.initial_prompt = hint;

	char *out = NULL;
	size_t used = 0;
	if(whisper_full(ctx, params, pcm, count) == 0)
	{
		int segments = whisper_full_n_segments(ctx);
		for(int i = 0; i < segments; i++)
		{
			const char *text = whisper_full_get_segment_text(ctx, i);
			size_t len = text ? strlen(text) : 0;
			char *grown = realloc(out, used + len + 2);
			if(!grown)
				break;
			out = grown;
			memcpy(out + used, text, len);
			used += len;
			out[used++] = '\n';
			out[used] = 0;
		}
	}
	free(pcm);
	if(hint)
		(*env)->ReleaseStringUTFChars(env, prompt, hint);
	/* NewStringUTF değiştirilmiş UTF-8 ister: ASCII dışı baytlar atılır (İngilizce metin). */
	if(out)
		for(char *c = out; *c; c++)
			if(*c & 0x80) *c = ' ';
	jstring result = (*env)->NewStringUTF(env, out ? out : "");
	free(out);
	return result;
}
