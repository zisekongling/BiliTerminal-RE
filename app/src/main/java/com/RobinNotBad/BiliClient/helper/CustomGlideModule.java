package com.RobinNotBad.BiliClient.helper;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.RobinNotBad.BiliClient.BuildConfig;
import com.RobinNotBad.BiliClient.util.ImageRequestPolicy;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.OptionalFeatures;
import com.RobinNotBad.BiliClient.util.PerformanceManager;
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor;
import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.engine.cache.LruResourceCache;
import com.bumptech.glide.load.engine.cache.MemorySizeCalculator;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.request.RequestOptions;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.ConnectionPool;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 必须使用 Java 编写：工程未接入 kapt/ksp，app/build.gradle 使用 Java annotationProcessor
 * 处理 Glide 注解；原 Kotlin 版本不会被处理器扫描，导致 GeneratedAppGlideModuleImpl 从未生成，
 * RGB_565、缓存上限与图片请求会话头隔离均未在运行时生效。
 */
@GlideModule
public class CustomGlideModule extends AppGlideModule {

    @Override
    public void applyOptions(@NonNull Context context, @NonNull GlideBuilder builder) {
        // 根据设备性能动态调整缓存大小，同时受 MemorySizeCalculator 约束，避免小堆手表配额过大触发 OOM
        long diskCacheSizeMB = PerformanceManager.INSTANCE.getGlideDiskCacheSizeMB();
        long perfMemoryBytes = PerformanceManager.INSTANCE.getGlideMemoryCacheSizeMB() * 1024L * 1024L;
        MemorySizeCalculator calculator = new MemorySizeCalculator.Builder(context).build();
        long memoryCacheSizeBytes = Math.min(perfMemoryBytes, calculator.getMemoryCacheSize());

        // 仅在 Debug 包开启 VERBOSE，Release 会被 R8 折叠
        if (BuildConfig.DEBUG) {
            builder.setLogLevel(Log.VERBOSE);
        }

        RequestOptions defaultOptions = new RequestOptions().format(DecodeFormat.PREFER_RGB_565);
        // 仅在非高性能设备上禁用硬件位图以节省内存
        if (!PerformanceManager.INSTANCE.isHardwareBitmapEnabled()) {
            defaultOptions = defaultOptions.disallowHardwareConfig();
        }

        builder.setDiskCache(new InternalCacheDiskCacheFactory(context, diskCacheSizeMB * 1024L * 1024L))
                .setMemoryCache(new LruResourceCache(memoryCacheSizeBytes))
                .setDefaultRequestOptions(defaultOptions);
    }

    @Override
    public void registerComponents(@NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        // 按目标域名收敛会话头：仅 B 站白名单域带会话头，站外域及重定向跳只留 UA
        Interceptor sessionFilter = chain -> {
            Request request = chain.request();
            String url = request.url().toString();
            ImageRequestPolicy.ParsedUrl parsed = ImageRequestPolicy.parse(url);
            Request.Builder requestBuilder = request.newBuilder();
            for (String name : ImageRequestPolicy.INSTANCE.headersToRemove(parsed)) {
                requestBuilder.removeHeader(name);
            }
            for (Map.Entry<String, String> entry : ImageRequestPolicy.INSTANCE.headersFor(parsed, NetWorkUtil.webHeaders).entrySet()) {
                requestBuilder.header(entry.getKey(), entry.getValue());
            }
            for (String name : OptionalFeatures.INSTANCE.optionalImageHeadersToStrip()) {
                requestBuilder.removeHeader(name);
            }
            for (Map.Entry<String, String> entry : OptionalFeatures.INSTANCE.optionalImageHeaders(url).entrySet()) {
                requestBuilder.header(entry.getKey(), entry.getValue());
            }
            return chain.proceed(requestBuilder.build());
        };

        // 仅记录真实网络跳的耗时与 IO 异常，排除主动取消（Canceled），避免快速划列表误触发弱网降档
        Interceptor telemetryInterceptor = chain -> {
            long startNs = System.nanoTime();
            try {
                Response response = chain.proceed(chain.request());
                long rttMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
                WeakNetworkMonitor.recordSuccess(rttMs);
                return response;
            } catch (IOException e) {
                if (!chain.call().isCanceled() && !"Canceled".equalsIgnoreCase(e.getMessage())) {
                    long rttMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
                    WeakNetworkMonitor.recordFailure(rttMs);
                }
                throw e;
            }
        };

        OkHttpClient.Builder builder = NetWorkUtil.setOkHttpSsl(new OkHttpClient.Builder())
                .addInterceptor(sessionFilter)
                // 网络拦截器对每一跳再过滤一次，防止跨主机 302 泄露会话头
                .addNetworkInterceptor(sessionFilter)
                // 放在 sessionFilter 之后，仅观测清理后的真实网络尝试且不影响安全语义
                .addNetworkInterceptor(telemetryInterceptor);

        // 图片请求为短连接/复用 HTTP，不设 8s pingInterval 以免持续唤醒手表射频；
        // 显式收敛超时与连接池，避免弱网长时间死等同时兼顾手表 TLS 握手余量
        OkHttpClient client = builder
                .dns(new NetWorkUtil.Inet4Selector())
                .connectionPool(new ConnectionPool(5, 2, TimeUnit.MINUTES))
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .build();

        registry.replace(GlideUrl.class, InputStream.class, new OkHttpUrlLoader.Factory(client));
    }
}
