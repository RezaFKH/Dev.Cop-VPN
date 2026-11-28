# ادغام Aether در Dev.Cop VPN

وضعیت: اتصال کد به اپ در حال انجام است؛ build و آزمون دستگاه هنوز تأیید نشده‌اند. منبع vendored در `third_party/aether-upstream/` با مجوز AGPL-3.0-only نگهداری می‌شود.

## معماری فعلی

- **PattNG/Aether مبنای موتور و اسکنر است.** PattNG خودش probe مستقل MASQUE نمی‌سازد؛ `AetherScanner.kt` عملیات اسکن را به Aether واگذار می‌کند و endpoint انتخاب‌شده را از نتیجهٔ core می‌گیرد. Dev.Cop نیز از API اسکن بومی Aether از طریق JNI استفاده می‌کند.
- در Aether، `prober.rs` انتخاب candidate و transport/port، خانوادهٔ IP، حالت‌های `balanced`, `verified`, `thorough`, `ironclad` و اعتبارسنجی مسیر داده را مدیریت می‌کند. حالت ironclad درخواست HTTP واقعی را از داخل تونل می‌سنجد.
- WarpScout و MASQUE-Generator فقط برای بخش MASQUE استفاده می‌شوند: scanner برای H2 رنج‌های Cloudflare `162.159.198.0/24`, `162.159.199.0/24`, `2606:4700:103::/48`, و `2606:4700:104::/48` را با پورت‌های MASQUE بررسی می‌کند؛ H2 با CONNECT-IP data check اعتبارسنجی می‌شود. هیچ اسکن WireGuard یا سرویس دیگر، generator کانفیگ کلاینت‌های دیگر یا کد غیرضروری از این پروژه‌ها وارد نشده است.
- هویت Aether با مسیر رسمی native provision/open می‌شود و در `noBackupFilesDir` اپ ذخیره می‌شود؛ writer بومی با permission `0600` می‌نویسد. کلید خصوصی، access token و JSON ثبت‌نام نباید در log، intent یا گزارش تشخیصی بیایند.
- `VpnService` سوکت‌پروتکتور را قبل از tunnel ثبت می‌کند و descriptor اصلی TUN را تا پایان native stop نگه می‌دارد. failure در محافظت socket باید fail-closed بماند.
- APK بومی فعلاً فقط برای `arm64-v8a` پیکربندی شده است. build بدون کتابخانهٔ Aether صرفاً برای کار UI است و VPN قابل‌استفاده‌ای ایجاد نمی‌کند.

## تغییرات در این دور

- افزودن JNI برای `aether_scan_start` و پالایش پاسخ‌ها با allowlist محدود؛ خروجی اسکن فقط endpoint و RTT لازم را عبور می‌دهد و فیلدهای credential حذف می‌شوند.
- جایگزینی مسیر Go در Android facade با native Aether tunnel و استفاده از یک core یکسان برای scan و connect؛ سرویس VPN ابتدا TUN تمام‌مسیر و socket protector اجباری را نصب می‌کند، سپس endpoint ذخیره‌شده را verify می‌کند یا اسکن تازه می‌گیرد. پس از خطای H2/H3 اسکن مجدد خودکار انجام می‌شود، مگر آنکه کاربر override دستی داده باشد.
- افزودن منوی کناری با بخش کلید MASQUE، اسکنر endpoint، تنظیمات و درباره؛ بخش کلید همان native Aether provisioning را به‌کار می‌برد که معادل مرحلهٔ `--register masque` در PattNG است و private key را نمایش نمی‌دهد.
- صفحهٔ اسکن اکنون کیفیت، IPv4/IPv6/dual-stack و حامل H2/H3/Auto را انتخاب می‌کند؛ Auto در صورت بی‌نتیجه‌بودن H3 به اسکن H2 روی رنج‌های مشخص‌شده می‌رود و نتیجه با data-plane اعتبارسنجی می‌شود.
- رابط edge-to-edge با safe drawing insets محافظت شده تا محتوا زیر notch و نوارهای سیستم نرود.
- registration از مسیر Aether انجام می‌شود؛ فایل identity محلی و تنظیمات قبلیِ encrypted Go پس از ثبت موفق پاک می‌شوند. Reset هویت محلی را حذف می‌کند؛ در حال حاضر لغو remote registration پیاده نشده و UI این محدودیت را اعلام می‌کند.
- Gradle و CI برای build کتابخانهٔ Aether روی arm64 تنظیم شده‌اند.

## محدودیت‌ها و پذیرش باقی‌مانده

- این محیط `cargo`, `rustc`, `go`, `java` و Android SDK/NDK ندارد؛ بنابراین Kotlin/Rust compile، test، apk assemble و APK install این تغییرات **اجرا نشده‌اند**.
- هنوز باید روی POCO X5 Pro و شبکه‌های واقعی ثبت‌نام، اسکن، data plane، اتصال H2، DNS، IPv4/IPv6، screen-off، جابه‌جایی شبکه، cancel/stop و fail-closed را آزمایش کرد.
- آمار bytes up/down از شمارندهٔ packetهای TUN به UI وصل شده است؛ هنوز باید با انتقال واقعی داده روی دستگاه صحت آن بررسی شود.
- Identity Aether در فایل خصوصی اپ نگهداری می‌شود؛ هرچند permission فایل `0600` و Android sandbox برقرار است، این مسیر هنوز SecureStore مبتنی بر Android Keystore نیست.
- Aether با AGPL-3.0-only است. حفظ مجوز/اعلان‌ها و انتشار source متناظر برای توزیع باید جداگانه بررسی و تأیید شود. انتخاب فنی ادغام به‌تنهایی مجوز توزیع APK نیست.

## معیار پذیرش دستگاه

1. CI باید Rust formatting/tests و `assembleDebug` arm64 را کامل کند.
2. روی POCO X5 Pro ثبت‌نام تازه و scan در حالت‌های مختلف، از جمله dual-stack و ironclad، نتیجهٔ قابل‌تکرار بدهد.
3. endpoint انتخاب‌شده را Dev.Cop همان core و همان identity برای TUN مصرف کند؛ handshake تنها برای اعلام connected کافی نیست.
4. هنگام stop، لغو job، revoke یا خطای protect، هیچ ترافیکی از مسیر فیزیکی نشت نکند.
5. logcat و گزارش‌های خروجی نباید private key، token، certificate key، registration payload یا JSON محرمانه را نشان دهند.
