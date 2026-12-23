# 第三方服务证书轮换排障

## 故障原因

旧版在 OkHttp 和 Android 网络安全配置中都固定了公钥。证书续期沿用原公钥，或新链仍命中已配置的中间证书时，连接可以继续。第三方更换 CA 或切换到未覆盖的证书链时，即使系统信任新证书，旧客户端也可能断连。补一张叶子证书只能暂时覆盖某条链。

## v1.7.6 起的维护规则

- HTTPS 和 WSS 采用系统 CA、有效期和主机名校验，继续禁止明文。放弃钉扎对可信 CA 误签的额外防护，避免第三方换链迫使用户升级。旧版需更新一次才能生效。APK 安装签名独立，保持原签名密钥。
- 合并上游改动时同时检查 AppModule.kt 和 network_security_config.xml。不要为第三方站点重新写死公钥，也不要信任所有证书、忽略主机名或跳过 WebView 证书错误。
- 发布前运行 `python3 tools/verify-certificate-pins.py` 离线检查配置。保留旧脚本名以兼容 CI。联网检查加 `--check-expiry --json`，检查八个域名及 14 天内到期提醒。联网结果不阻断发布。

## 再次断连时

先记录域名、系统版本和错误。连接超时先比较不同网络、DNS 和代理；握手失败再查设备时间、主机名、证书链和系统根证书。CI 与旧手机的信任库可能不同。旧工作流告警若仍写着 pin mismatch，以 JSON 明细为准，不要据此直接补钉或发版。

参考 [Android TLS 指南](https://developer.android.com/privacy-and-security/security-ssl)。
