<img src="artwork/logo.svg" width="96" alt="vmessprotocol">

# vmessprotocol

نسخه آزمایشی اندروید ۱۰ به بالا با رابط فارسی و رنگ‌های PattNG. فقط لینک اشتراک سرویس vmessprotocol پذیرفته می‌شود. هیچ اطلاعاتی از مشتری در این مخزن قرار ندهید.

## استفاده

لینک ساب را وارد کنید و «دریافت و به‌روزرسانی» را بزنید. یک سرور از فهرست مشترک WARP و اشتراک انتخاب کنید. پس از قطع اتصال امکان تغییر پروفایل و اشتراک وجود دارد. تست TCP برای سرورهای دارای آدرس ثابت است.

اتصال جدید به پاسخ معتبر مسیر info نیاز دارد. وضعیت اشتراک فعال در زمان اتصال هر ۴٫۵ تا ۵ دقیقه بررسی می‌شود. در خطای موقت شبکه، اتصال فعلی حداکثر تا ۳۰ دقیقه پس از آخرین تأیید و تا پیش از انقضا برقرار می‌ماند. پاسخ غیرفعال مهلت ندارد. WARP مستقیماً از سرویس کلادفلر استفاده می‌کند و مصرف آن از سهمیه سرور کسر نمی‌شود. این محدودیت در کلاینت اعمال می‌شود و در برابر تغییر سورس تضمین اجرایی ندارد.

## Build and verification

The repository contains changes to [PattNG](https://github.com/patterniha/PattNG/tree/5f9c8a7b66ff96ac9ae6406ad0c62bbe9ce5ba84), based on [v2rayNG](https://github.com/2dust/v2rayNG). Source and native dependencies are checked out at build time. The Android workflow adapts PattNG's build steps. Upstream copyright and license notices apply. Preserve these, the corresponding sources and build instructions when redistributing. No production signing material is used.

Run `bash tests/check.sh` with a JDK. To inspect the merged source on a fresh checkout:

```sh
git clone https://github.com/patterniha/PattNG.git source
git -C source checkout --detach 5f9c8a7b66ff96ac9ae6406ad0c62bbe9ce5ba84
git -C source submodule update --init --recursive
python3 apply.py source
```

See [Actions](https://github.com/ramin346/vmessng/actions/workflows/android.yml) for the complete native build and debug APK artifact. Debug signing keys are ephemeral. Use a disposable test subscription on a test phone before distribution. Verify the panel returns active status, used_traffic, data_limit and expire from the info endpoint and plain or Base64 proxy links from the subscription endpoint without redirects. Test denial, expiry while backgrounded, renewal, temporary network failure and a fresh WARP registration. No administrator API or direct database connection is used.
