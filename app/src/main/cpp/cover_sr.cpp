// 封面超分 JNI：Real-ESRGAN realesr-animevideov3 x3 + ncnn（CPU）
// 2026-12-26 用户拍板借封面+超分都加。Vulkan 版 .so 太大（包涨超批准的
// 约 7MB），用 CPU 版 ncnn：一本书只处理一张封面、后台跑、结果缓存，
// 慢几秒可接受。分块 tile=128 + prepadding=10（官方 main.cpp 口径），
// 归一化 RGB/255，输出 clamp 回像素。alpha 不进网络（封面按不透明处理）。
// 预编译 .so 放 jniLibs/arm64-v8a，CI 无 NDK 配置不依赖 CI 编译；
// 重编脚本 tools/build-cover-sr.sh（需 NDK + ncnn android 非 Vulkan 包）。
#include <jni.h>
#include <algorithm>
#include <cstring>
#include <mutex>
#include <vector>

#include "ncnn/net.h"

namespace {
ncnn::Net g_net;
bool g_loaded = false;
std::mutex g_mutex;
constexpr int kScale = 3;
constexpr int kTile = 128;
constexpr int kPrepad = 10;
}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_aaa0820_audiobook_ui_CoverSuperRes_nativeInit(
    JNIEnv* env, jobject /*thiz*/, jbyteArray param, jbyteArray bin) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_loaded) return JNI_TRUE;
    if (param == nullptr || bin == nullptr) return JNI_FALSE;
    jsize param_len = env->GetArrayLength(param);
    jsize bin_len = env->GetArrayLength(bin);
    std::vector<unsigned char> param_buf(param_len);
    std::vector<unsigned char> bin_buf(bin_len);
    env->GetByteArrayRegion(param, 0, param_len,
                            reinterpret_cast<jbyte*>(param_buf.data()));
    env->GetByteArrayRegion(bin, 0, bin_len,
                            reinterpret_cast<jbyte*>(bin_buf.data()));
    if (env->ExceptionCheck()) return JNI_FALSE;

    g_net.opt.use_vulkan_compute = false;
    g_net.opt.use_fp16_packed = true;
    g_net.opt.use_fp16_storage = true;
    g_net.opt.use_fp16_arithmetic = false;
    g_net.opt.use_int8_storage = true;
    g_net.opt.num_threads = 4;
    // load_param/load_model 内存版会拷贝权重，buffer 可释放
    if (g_net.load_param(param_buf.data()) != 0) return JNI_FALSE;
    if (g_net.load_model(bin_buf.data()) != 0) return JNI_FALSE;
    g_loaded = true;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_aaa0820_audiobook_ui_CoverSuperRes_nativeUpscale(
    JNIEnv* env, jobject /*thiz*/, jbyteArray rgb, jint width, jint height) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_loaded || rgb == nullptr || width <= 0 || height <= 0) return nullptr;
    const int w = width;
    const int h = height;
    if (env->GetArrayLength(rgb) < w * h * 3) return nullptr;
    std::vector<unsigned char> src(w * h * 3);
    env->GetByteArrayRegion(rgb, 0, w * h * 3,
                            reinterpret_cast<jbyte*>(src.data()));
    if (env->ExceptionCheck()) return nullptr;

    const int out_w = w * kScale;
    const int out_h = h * kScale;
    std::vector<unsigned char> dst(out_w * out_h * 3);

    const float norm[3] = {1.0f / 255.0f, 1.0f / 255.0f, 1.0f / 255.0f};
    for (int ty = 0; ty < h; ty += kTile) {
        for (int tx = 0; tx < w; tx += kTile) {
            const int tile_w = std::min(kTile, w - tx);
            const int tile_h = std::min(kTile, h - ty);
            const int pad_w = tile_w + kPrepad * 2;
            const int pad_h = tile_h + kPrepad * 2;
            // 带 padding 取块，边缘钳制复制（官方 prepadding 口径）
            std::vector<unsigned char> tile(pad_w * pad_h * 3);
            for (int y = 0; y < pad_h; ++y) {
                const int sy = std::min(h - 1, std::max(0, ty + y - kPrepad));
                for (int x = 0; x < pad_w; ++x) {
                    const int sx = std::min(w - 1, std::max(0, tx + x - kPrepad));
                    std::memcpy(&tile[(y * pad_w + x) * 3],
                                &src[(sy * w + sx) * 3], 3);
                }
            }
            ncnn::Mat in = ncnn::Mat::from_pixels(
                tile.data(), ncnn::Mat::PIXEL_RGB, pad_w, pad_h);
            in.substract_mean_normalize(nullptr, norm);
            ncnn::Extractor ex = g_net.create_extractor();
            ex.input("data", in);
            ncnn::Mat out;
            if (ex.extract("output", out) != 0) return nullptr;
            // 裁掉 padding 对应的输出边缘（prepad*scale），写回整图
            const int crop = kPrepad * kScale;
            for (int y = 0; y < tile_h * kScale; ++y) {
                const int dy = ty * kScale + y;
                for (int x = 0; x < tile_w * kScale; ++x) {
                    const int dx = tx * kScale + x;
                    unsigned char* p = &dst[(dy * out_w + dx) * 3];
                    for (int c = 0; c < 3; ++c) {
                        float v = out.channel(c).row(y + crop)[x + crop] * 255.0f;
                        p[c] = static_cast<unsigned char>(
                            std::min(255.0f, std::max(0.0f, v + 0.5f)));
                    }
                }
            }
        }
    }

    jbyteArray result = env->NewByteArray(out_w * out_h * 3);
    if (result == nullptr) return nullptr;
    env->SetByteArrayRegion(result, 0, out_w * out_h * 3,
                            reinterpret_cast<const jbyte*>(dst.data()));
    return result;
}
