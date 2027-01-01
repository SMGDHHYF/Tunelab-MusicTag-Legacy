package com.tunelab.musictag.plugin;

/**
 * 暴露给插件脚本的宿主能力（JS 侧通过 {@code Platform.*} 调用）。
 *
 * 必须是 **interface**：QuickJS 的 {@code set(name, Class, obj)} 只接受接口绑定，
 * 传普通类会抛 "Only interfaces can be bound"。实现见 {@link PluginHostImpl}。
 *
 * 约定：参数与返回值一律是字符串，避免 JS 对象跨语言传递的坑。
 * 方法名会被 R8 保留，见 proguard-rules.pro 里的 keep 规则。
 */
public interface PluginHost {

    String version();

    String userAgent();

    String log(String level, String msg);

    String httpGet(String url, String headersJson);

    String httpPost(String url, String body, String headersJson);

    String httpGetBase64(String url, String headersJson);

    String cacheGet(String key);

    String cacheSet(String key, String value);

    String cacheRemove(String key);

    String cacheClear();

    String base64Encode(String text);

    String base64Decode(String text);

    String md5(String text);

    /** 解密酷狗 KRC（去 4 字节头 + XOR + zlib 解压），返回 KRC 文本。 */
    String decodeKrc(String base64);
}
