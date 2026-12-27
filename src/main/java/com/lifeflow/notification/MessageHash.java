package com.lifeflow.notification;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 通知内容的规范化与哈希工具。
 *
 * <p>同一条通知可能因粘贴来源不同而带有回车/换行差异或首尾空白。
 * 这里统一换行符并去掉首尾空白后再计算 SHA-256，使内容相同的通知可以复用来源记录；
 * 是否跳过任务只由当前仍存在的未完成任务决定。</p>
 */
public final class MessageHash {

    private MessageHash() {
    }

    /** 规范化原始通知文本：统一换行为 LF，并去掉首尾空白。 */
    public static String normalize(String rawText) {
        if (rawText == null) {
            return "";
        }
        return rawText.replace("\r\n", "\n").replace('\r', '\n').strip();
    }

    /** 返回规范化后通知文本的 SHA-256（小写十六进制字符串）。 */
    public static String contentHash(String rawText) {
        String normalized = normalize(rawText);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前环境不支持 SHA-256", exception);
        }
    }
}
