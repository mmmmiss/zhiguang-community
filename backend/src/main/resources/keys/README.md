# 密钥目录

`private.pem` / `public.pem` 是 JWT RS256 签名用的密钥对，**不纳入版本控制**。

克隆仓库后先执行一次生成：

```bash
java tools/GenKeys.java backend/src/main/resources/keys
```

生成的私钥只用于本地/演示环境，不要用于任何真实服务。
