package com.RobinNotBad.BiliClient.api;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.os.Process;
import android.provider.MediaStore;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import com.RobinNotBad.BiliClient.util.Result;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 图片上传（投稿图床 upload_bfs）。
 *
 * <p>本类只负责「把本地 Uri 变成可上传的字节」与「把上传结果变成 B 站 pics 节点」两件事。
 * 真正的 HTTP 上传有意复用 {@link ReplyApi#uploadReplyImage(byte[], String, String, String)}——
 * 上游是单独抄了一份上传实现，但两处请求体（file_up / biz / category=daily / csrf）、
 * 地址（api.bilibili.com/x/dynamic/feed/draw/upload_bfs）与鉴权头完全一致，
 * 再抄一份只会让以后改上传逻辑要改两个地方。动态图与评论图走同一个 biz
 * （{@link #BIZ_DYNAMIC} = new_dyn，评论的 pictures 只认这个目录下的图），私信图走
 * {@link #BIZ_MESSAGE}（im）。
 */
public class ImageApi {

    /** 图片动态 / 评论图的业务标识（投稿图床，`/bfs/new_dyn/`）。 */
    public static final String BIZ_DYNAMIC = ReplyApi.BIZ_DYNAMIC;
    /** 私信图片的业务标识（IM 图床，`/bfs/im/`）。 */
    public static final String BIZ_MESSAGE = ReplyApi.BIZ_MESSAGE;

    /** GIF 原样透传的上限。 */
    private static final int GIF_MAX_SIZE = 20 * 1024 * 1024;
    /** PNG 原样透传（保住透明通道）的上限。 */
    private static final int PNG_MAX_SIZE = 8 * 1024 * 1024;
    /** 重新编码时的最长边上限。 */
    private static final int MAX_COMPRESS_EDGE = 2048;
    /** 一条动态最多几张图（B 站限制）。 */
    public static final int MAX_IMAGE_COUNT = 9;

    private ImageApi() {
    }

    /** 待上传的图片：data 是原始字节，fileName / mimeType 决定服务端按什么格式解析。 */
    public static class PreparedImage {
        public final byte[] data;
        public final String fileName;
        public final String mimeType;

        public PreparedImage(byte[] data, String fileName, String mimeType) {
            this.data = data;
            this.fileName = fileName;
            this.mimeType = mimeType;
        }
    }

    /** 上传成功后的图片信息。 */
    public static class UploadedImage {
        public final String url;
        public final int width;
        public final int height;
        /**
         * 图片大小，单位 KB（小数）。
         *
         * <p>与 {@link ReplyApi.UploadImageData#img_size} 保持一致用 double：
         * 服务端返回的是小数 KB（官方示例 {@code "img_size": 6.261}，
         * bilibili-API/docs/dynamic/publish.md:66），用整型存会把小数截断。
         */
        public final double size;

        public UploadedImage(String url, int width, int height, double size) {
            this.url = url;
            this.width = width;
            this.height = height;
            this.size = size;
        }

        /** 转成动态 pics 数组里的一项。 */
        public JSONObject toDynamicPicJson() throws JSONException {
            return new JSONObject()
                    .put("img_src", url)
                    .put("img_width", width)
                    .put("img_height", height)
                    .put("img_size", size);
        }
    }

    /**
     * 准备要上传的图片。
     *
     * <p>不能一律解码后压成 JPEG：那样 GIF 动图会变成一张静帧、PNG 的透明通道会被填成底，
     * 而这两类在动态里都很常见。所以按真实类型分流：
     * <ul>
     *   <li>GIF：动图没法用 {@link Bitmap} 重新编码，只能原样透传（超过 20MB 才拒绝）</li>
     *   <li>PNG 且不超过 8MB：原样透传，保住透明通道</li>
     *   <li>其余（过大的 PNG、JPEG、WEBP 等）：按最长边采样后压成 JPEG 90</li>
     * </ul>
     *
     * <p>有意偏离上游：上游在这里读 EXIF 把照片摆正，那依赖 androidx.exifinterface，
     * 本项目没有这个依赖且不允许加，所以本实现与 {@code WriteReplyActivity} 的带图评论一致——
     * 不处理 EXIF 旋转，竖拍照片可能出现方向不对。
     *
     * @param context 用于取 ContentResolver
     * @param uri     选到的图片 Uri
     * @return 可上传的图片
     * @throws IOException 图片过大 / 读不出 / 解码失败
     */
    public static PreparedImage prepareImage(Context context, Uri uri) throws IOException {
        return preparePickedImage(context, uri, false);
    }

    /** 头像接口只收 JPEG；共享同一份字节上限、受权来源和采样逻辑。 */
    public static PreparedImage prepareAvatar(Context context, Uri uri) throws IOException {
        return preparePickedImage(context, uri, true);
    }

    private static PreparedImage preparePickedImage(Context context, Uri uri, boolean avatar) throws IOException {
        ImageSnapshot.checkInterrupted();
        checkReadableSelection(context, uri);
        String name = (avatar ? "avatar_" : "img_") + System.currentTimeMillis();
        try (ImageSnapshot image = new ImageSnapshot(context.getCacheDir())) {
            // Open the selected URI ONCE. The header, bounds, pixels and uploaded bytes all come
            // from that same immutable snapshot, not a provider which may change between opens.
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                image.copy(input, ImageSnapshot.MAX_BYTES);
            } catch (SecurityException | java.io.FileNotFoundException denied) {
                throw new IOException("图片读取权限已失效，请重新选择");
            }
            ImageSnapshot.checkInterrupted();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(image.file.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("无法解码图片");
            String type = bounds.outMimeType; // decoder signature, not untrusted provider metadata
            if (!avatar && "image/gif".equals(type)) {
                if (image.file.length() > GIF_MAX_SIZE) throw new IOException("GIF过大（超过20MB），请换一张");
                return new PreparedImage(image.bytes(GIF_MAX_SIZE), name + ".gif", "image/gif");
            }
            if (!avatar && "image/png".equals(type) && image.file.length() <= PNG_MAX_SIZE) {
                return new PreparedImage(image.bytes(PNG_MAX_SIZE), name + ".png", "image/png");
            }

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            options.inSampleSize = ImageSnapshot.sampleSize(bounds.outWidth, bounds.outHeight,
                    avatar ? 1024 : MAX_COMPRESS_EDGE);
            try (ImageSnapshot jpeg = new ImageSnapshot(context.getCacheDir())) {
                ImageSnapshot.checkInterrupted();
                Bitmap bitmap = BitmapFactory.decodeFile(image.file.getPath(), options);
                if (bitmap == null) throw new IOException("解码图片失败");
                try (FileOutputStream out = new FileOutputStream(jpeg.file)) {
                    ImageSnapshot.checkInterrupted();
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw new IOException("图片编码失败");
                } finally {
                    bitmap.recycle();
                }
                return new PreparedImage(jpeg.bytes(ImageSnapshot.MAX_BYTES), name + ".jpg", "image/jpeg");
            }
        }
    }

    private static void checkReadableSelection(Context context, Uri uri) throws IOException {
        if (context == null || uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || uri.getAuthority() == null || uri.getAuthority().isEmpty()) throw new IOException("图片地址无效");
        String authority = uri.getAuthority();
        if (authority.contains("@")) throw new IOException("不支持跨用户图片地址");
        ProviderInfo info = context.getPackageManager().resolveContentProvider(authority, 0);
        if (info != null && info.applicationInfo != null && info.applicationInfo.uid == Process.myUid())
            throw new IOException("不能从应用内部提供程序读取选图");
        if (context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED) return;
        // Built-in gallery returns a MediaStore image row, not a picker grant. Let MediaProvider
        // enforce the actual read (old READ_EXTERNAL_STORAGE, scoped/selected access or ownership).
        java.util.List<String> path = uri.getPathSegments();
        if (MediaStore.AUTHORITY.equals(authority) && path.size() == 4 && !path.get(0).isEmpty()
                && "images".equals(path.get(1)) && "media".equals(path.get(2))
                && path.get(3).matches("[0-9]+")) return;
        throw new IOException("没有图片读取权限，请重新选择");
    }

    /**
     * 上传图片到图床。
     *
     * @param data     图片数据，来自 {@link #prepareImage}
     * @param fileName 文件名（含扩展名）
     * @param mimeType 图片真实 MIME 类型，必须与数据真实格式一致
     * @param biz      业务标识，动态图与评论图传 {@link #BIZ_DYNAMIC}，私信图传 {@link #BIZ_MESSAGE}
     * @return 成功为 {@link UploadedImage}，失败为原始异常
     */
    public static Result<UploadedImage> uploadImage(byte[] data, String fileName, String mimeType, String biz) {
        if (data == null || data.length == 0) {
            return Result.failure(new IOException("图片数据为空"));
        }
        try {
            ReplyApi.UploadImageData raw = ReplyApi.uploadReplyImage(data, fileName, mimeType, biz).getOrThrow();
            return Result.success(new UploadedImage(raw.image_url, raw.image_width, raw.image_height, raw.img_size));
        } catch (Exception e) {
            return Result.failure(e);
        }
    }
}
