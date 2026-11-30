package com.tongji.auth.api.dto;

import com.tongji.auth.verification.VerificationScene;

/**
 * 发送验证码响应。
 * <p>
 * 返回规范化后的账号、场景，以及验证码有效期（秒）。
 * 开发模式下（devEchoEnabled）附带明文验证码 devCode，便于本地联调。
 */
public record SendCodeResponse(
        String identifier,
        VerificationScene scene,
        int expireSeconds,
        String devCode
) {
}
