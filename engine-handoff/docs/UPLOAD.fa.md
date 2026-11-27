# راهنمای انتقال دستی به مخزن موتور

این پوشه یک **بذر سورس** برای مخزن خصوصی `RezaFKH/devcop-masque-engine` است، نه موتور آمادهٔ اندروید. تا وقتی آداپتر TUN، محافظ سوکت `VpnService.protect()`، callbackها و binding اندروید اضافه و آزمایش نشده‌اند، این سورس را به اپ وصل یا منتشر نکن.

## انتقال به GitHub

1. مخزن خصوصی `RezaFKH/devcop-masque-engine` را در مرورگر باز کن.
2. اگر مخزن خالی است، از **Add file → Upload files** استفاده کن.
3. **محتویات** پوشهٔ `engine-handoff` را در ریشهٔ مخزن بارگذاری کن؛ خود پوشهٔ `engine-handoff` را به‌عنوان یک زیرپوشه نساز. بعد از بارگذاری باید `go.mod` و پوشه‌های `api/`, `internal/`, `android/`, `docs/`, `.github/` در ریشه باشند.
4. تغییر را با پیام `chore: import MASQUE engine core seed` ثبت کن.
5. مخزن را خصوصی نگه دار؛ فعلاً Release یا تگ نساز.

اگر وب‌سایت GitHub نتوانست چندپوشه‌ای را یک‌جا بارگذاری کند، همهٔ فایل‌ها را ابتدا در کامپیوترت داخل یک پوشه استخراج کن؛ سپس پوشه‌ها را به‌صورت دسته‌ای با **Upload files** بارگذاری کن یا از Git محلی استفاده کن.

## محتویات این بذر

- هستهٔ MASQUE/CONNECT-IP از snapshot مشخص‌شده در `UPSTREAM.md`، با مجوز MIT و حفظ اعلان‌های حق‌نشر.
- `go.mod` و `go.sum` با مسیر ماژول `github.com/RezaFKH/devcop-masque-engine`.
- CI اولیه برای `go test`, `go vet` و `go build`.
- قرارداد و فهرست کارهای پورت اندروید در `docs/ANDROID_PORT.md`.

**این بذر هنوز اتصال VPN انجام نمی‌دهد.** پس از بارگذاری، باید کارهای بخش «Blocking work» در `README.md` و `docs/ANDROID_PORT.md` تکمیل شوند. ساختار و APIهای gomobile باید با ساخت واقعی تأیید شوند؛ قرارداد متنی به‌تنهایی تضمین سازگاری نیست.
