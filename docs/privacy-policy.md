# Dev.Cop VPN — Privacy Policy

_Last updated: 2026-11-27 · Applies to version 0.1.0 and later_

## English

**Dev.Cop VPN collects no personal data.** The app contains no analytics, advertising, or crash-reporting SDKs, and it does not operate any servers of its own.

What happens on your device:

- **Registration.** On first use, the app can register an anonymous device with Cloudflare's WARP service using a randomly generated key pair. No name, email, phone number, or account identifier is sent. The registration request carries a generic Android user-agent, your device model, a random serial string, your locale, and the current time (Cloudflare's terms acceptance timestamp).
- **Secrets at rest.** The generated private key, device ID and access token are stored on-device, encrypted with a Keystore-backed key (AES-256-GCM), and are excluded from backups. You can delete them at any time via **Settings → Reset identity**, which also asks Cloudflare to delete the device (best effort, requires network).
- **Tunnel traffic.** When connected, all IP traffic from this device is sent through Cloudflare's WARP network. **Cloudflare can see the traffic metadata and content of cleartext protocols, and your DNS queries** — this is inherent to any WARP client. Cloudflare's privacy policy governs how they handle it: https://www.cloudflare.com/privacypolicy/ . Dev.Cop VPN never sees, stores, or transmits any of this to anyone.
- **Endpoint scanner.** Runs only on explicit user action; it sends a bounded TCP/TLS+HTTP/2 and UDP/QUIC+HTTP/3 CONNECT-IP handshake to the candidate endpoints you configure and shows transport-specific failure details. Nothing is uploaded anywhere.
- **Logs.** The app keeps no traffic logs. Diagnostic information stays in local memory and is not uploaded.
- **Children.** The app is not directed at children under 16.

Data controller: there is no controller other than the app on your device. For questions or to request changes: open an issue at https://github.com/RezaFKH/devcop-app/issues .

## فارسی

**اپ Dev.Cop VPN هیچ دادهٔ شخصی جمع‌آوری نمی‌کند.** هیچ SDK آنالیز، تبلیغات یا گزارش کرش داخل اپ نیست و اپ سرور اختصاصی ندارد.

آنچه روی دستگاه شما اتفاق می‌افتد:

- **ثبت‌نام.** در استفادهٔ اول، اپ می‌تواند با یک جفت‌کلید تصادفی، دستگاه را به‌صورت ناشناس در سرویس WARP کلودفلر ثبت کند؛ هیچ نام، ایمیل یا شناسهٔ حسابی ارسال نمی‌شود. درخواست ثبت شامل User-Agent عمومی اندروید، مدل دستگاه، یک رشتهٔ سریال تصادفی، زبان و زمان پذیرش شرایط سرویس است.
- **رازها در حالت ذخیره.** کلید خصوصی، شناسهٔ دستگاه و توکن دسترسی، روی همین دستگاه و با کلید Keystore (AES-256-GCM) رمز و از پشتیبان‌گیری مستثنی می‌شوند. هر زمان می‌توانید از **تنظیمات ← بازنشانی هویت** آن‌ها را حذف کنید؛ این کار همچنین از کلودفلر می‌خواهد دستگاه را حذف کند (بهترین‌تلاش، نیازمند اینترنت).
- **ترافیک تونل.** در حالت متصل، تمام ترافیک IP این دستگاه از شبکهٔ WARP کلودفلر عبور می‌کند. **کلودفلر می‌تواند متادادهٔ ترافیک و محتوای پروتکل‌های رمزنشده و همچنین درخواست‌های DNS شما را ببیند** — این ذاتی هر کلاینت WARP است. سیاست حریم خصوصی کلودفلر نحوهٔ رسیدگی آن‌ها را تعیین می‌کند. اپ Dev.Cop VPN این داده‌ها را هرگز نمی‌بیند، ذخیره یا به‌جایی ارسال نمی‌کند.
- **اسکنر اندپوینت.** فقط با درخواست صریح شما اجرا می‌شود؛ بسته‌های handshake QUIC را به اندپوینت‌های کاندید می‌فرستد و نتایج را نشان می‌دهد. هیچ چیزی به‌جایی آپلود نمی‌شود.
- **لاگ.** اپ هیچ لاگی از ترافیک نگه نمی‌دارد. اطلاعات عیب‌یابی فقط در حافظهٔ محلی می‌ماند و آپلود نمی‌شود.
- **کودکان.** استفاده از اپ برای کودکان زیر ۱۶ سال در نظر گرفته نشده است.

مسئول داده: جز خود اپ روی دستگاه شما هیچ مسئولی وجود ندارد. برای پرسش یا درخواست تغییر: https://github.com/RezaFKH/devcop-app/issues
