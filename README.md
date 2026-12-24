<img src="artwork/logo.svg" width="96" alt="vmessprotocol">

# vmessprotocol

نسخه آزمایشی اندروید ۱۰ به بالا با رابط فارسی و رنگ‌های PattNG. فقط لینک اشتراک سرویس vmessprotocol پذیرفته می‌شود. هیچ اطلاعاتی از مشتری در این مخزن قرار ندهید.

## استفاده

لینک ساب را وارد کنید و «دریافت و به‌روزرسانی» را بزنید. یک سرور از فهرست مشترک WARP و اشتراک انتخاب کنید. پس از قطع اتصال امکان تغییر پروفایل و اشتراک وجود دارد. آزمایش تأخیر با اتصال واقعی انجام می‌شود. نتیجه‌های موفق از سریع به کند مرتب می‌شوند.

اتصال جدید به پاسخ معتبر مسیر info نیاز دارد. وضعیت اشتراک فعال در زمان اتصال هر ۴٫۵ تا ۵ دقیقه بررسی می‌شود. در خطای موقت شبکه، اتصال فعلی حداکثر تا ۳۰ دقیقه پس از آخرین تأیید و تا پیش از انقضا برقرار می‌ماند. پاسخ غیرفعال مهلت ندارد. WARP مستقیماً از سرویس کلادفلر استفاده می‌کند و مصرف آن از سهمیه سرور کسر نمی‌شود. این محدودیت در کلاینت اعمال می‌شود و در برابر تغییر سورس تضمین اجرایی ندارد.

## Build and verification

The repository contains changes to [PattNG](https://github.com/patterniha/PattNG/tree/5f9c8a7b66ff96ac9ae6406ad0c62bbe9ce5ba84), based on [v2rayNG](https://github.com/2dust/v2rayNG). Source and native dependencies are checked out at build time. The Android workflow adapts PattNG's build steps. Upstream copyright and license notices apply. Preserve these, the corresponding sources and build instructions when redistributing. Signing keys are not stored in this source tree.

Run `bash tests/check.sh` with a JDK. To inspect the merged source on a fresh checkout:

```sh
git clone https://github.com/patterniha/PattNG.git source
git -C source checkout --detach 5f9c8a7b66ff96ac9ae6406ad0c62bbe9ce5ba84
git -C source submodule update --init --recursive
python3 apply.py source
```

See [Actions](https://github.com/ramin346/vmessng/actions/workflows/android.yml) for the complete native build and unsigned APK artifact. Publish only signed APKs from Releases. Build artifacts are unsigned. Use a disposable test subscription on a test phone before distribution. Verify the panel returns active status, used_traffic, data_limit and expire from the info endpoint and plain or Base64 proxy links from the subscription endpoint without redirects. Test denial, expiry while backgrounded, renewal, temporary network failure and a fresh WARP registration. No administrator API or direct database connection is used.

## مدیریت WARP و اطلاعیه

[ویرایش تنظیمات](https://github.com/ramin346/vmessng/edit/main/control/settings.json) روی شاخه main انجام می‌شود. فایل عمومی است. رمز و لینک اشتراک در آن قرار ندهید. تغییر این فایل به ساخت برنامه نیاز ندارد.

- برای اطلاعیه، مقدار `notice.text` را بنویسید و هر بار `notice.id` را عوض کنید. متن خالی اطلاعیه را مخفی می‌کند. `until` زمان یونیکس به ثانیه است و صفر یعنی بدون انقضا.
- برای افزودن پروفایل، یکی از سطرهای فهرست `warp` را کپی و نام یکتا انتخاب کنید. حذف یک سطر آن پروفایل را برمی‌دارد. لیست خالی WARP را غیرفعال می‌کند.
- برای MASQUE، مقدار `transport` یکی از h2 و h3 است. برای `ip` از v4، v6 یا both و برای `fingerprint` از chrome، firefox یا go استفاده کنید. `sni` نام دامنه یا auto است. `endpoint` خالی یعنی اسکن خودکار، در غیر این صورت آی‌پی عمومی با پورت وارد کنید.
- اپ هنگام اجرا، با دکمه آپدیت ساب و در کار دوره‌ای تنظیمات را از گیت‌هاب دریافت می‌کند. هنگام قطع شبکه یا نامعتبر بودن تنظیمات، آخرین تنظیمات معتبر باقی می‌ماند. تغییر WARP پس از همگام‌سازی موفق ساب روی اتصال بعدی اعمال می‌شود.
- ساب تقریباً هر ساعت با WorkManager بروزرسانی می‌شود. صرفه‌جویی باتری یا نبود اینترنت می‌تواند آن را به تأخیر بیندازد. قرمز یعنی حداکثر سه روز یا ده درصد حجم باقی مانده است.
- برنامه نسخه‌های جدید همین مخزن، از جمله بتا، را بررسی می‌کند. دانلود خودکار روی شبکه بدون محدودیت حجم است. نصب به تأیید کاربر نیاز دارد. نسخه جدید باید دارای شماره نسخه بالاتر، امضای یکسان و هش منطبق با فایل انتشار باشد.

## Beta 5

برای ورود از دوربین یا عکس QR، گزینهٔ تغییر اشتراک را بزنید. پس از اسکن، دریافت اشتراک را تأیید کنید. با لمس وضعیت اتصال، تأخیر مسیر فعال مجدداً اندازه‌گیری می‌شود. پس از سه تست ناموفق، برنامه برای بازیابی اتصال تلاش می‌کند.

- عنوان پروفایل‌های وارپ مستقیماً از name، توضیح اختیاری از subtitle و عنوان کارت از warpLabel می‌آید.
- مصرف اصلی آخرین مقدار پنل است. مجموع آن با ترافیک ارسالی و دریافتی وارپ، هر دو نوع اتصال را در همین برنامه محدود می‌کند. پنل تغییر نمی‌کند. مصرف اصلی و مصرف سایر گوشی‌ها با تأخیر گزارش می‌شوند. کنترل محلی تقریباً هر ثانیه انجام می‌شود.
- [نصب VPS](backend/README.md) برای همگام‌سازی است. تا وقتی meterUrl خالی است، مصرف وارپ فقط روی گوشی ذخیره می‌شود و با پاک‌کردن دادهٔ اپ از دست می‌رود. پس از فعال‌سازی، مصرف محلی دوره در اولین همگام‌سازی ارسال می‌شود. ارسال مجدد هنگام بررسی اشتراک، تقریبا هر پنج دقیقه و هنگام قطع اتصال انجام می‌شود. توقف اجباری ممکن است مانع ارسال آخرین گزارش شود.
- شناسهٔ دوره از لینک و تفاضل lifetime_used_traffic و used_traffic محاسبه می‌شود. تغییر این تفاضل یا لینک دورهٔ جدید می‌سازد. اگر پنل مقدار مادام‌العمر ندهد، با همان لینک تمدید به‌تنهایی شمارندهٔ وارپ را صفر نمی‌کند. قبل از توزیع این رفتار را روی پنل خود تست کنید.
