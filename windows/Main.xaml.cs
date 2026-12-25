using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;
using Forms=System.Windows.Forms;

namespace VM;
public partial class Main:Window,IDisposable
{
    readonly Forms.NotifyIcon tray=new();
    readonly DispatcherTimer timer=new(){Interval=TimeSpan.FromSeconds(1)};
    readonly Brush normal,gradient;
    readonly SemaphoreSlim countLock=new(1,1);
    CancellationTokenSource? operation;
    Engine? engine;
    Plan? account;
    List<Profile> rows=[];
    string LinkValue=>Store.Get("link");
    Profile? Row=>Servers.SelectedItem as Profile;
    bool busy,exiting,testing,polling,checking,pinging;
    int errors,failures;
    long started,verifyAt,syncAt,lastOk,pingAt,retryAt,checkAt,rateAt;
    static readonly Brush Blue=new SolidColorBrush(Color.FromRgb(52,79,203)),Red=new SolidColorBrush(Color.FromRgb(187,43,75));
    static string Size(long b)=>b>=1073741824?$"{b/1073741824d:F2} GB":b>=1048576?$"{b/1048576d:F1} MB":$"{b/1024d:F0} KB";
    static string Id(Profile p)=>Store.Hash(p.Type+"\n"+p.Name+"\n"+p.Link);
    public Main(bool auto,bool smoke){
        InitializeComponent();normal=Days.Foreground;gradient=Fill.Background;
        Auto.IsChecked=Store.Get("auto")=="1";Tray.IsChecked=Store.Get("tray")=="1";
        Filter.Text=Store.Get("filter");Tun.IsChecked=Store.Get("tun")=="1";
        tray.Icon=System.Drawing.Icon.ExtractAssociatedIcon(Environment.ProcessPath!);
        tray.Text="vmessprotocol";tray.Visible=!smoke;
        tray.DoubleClick+=(_,_)=>ShowApp();
        tray.ContextMenuStrip=new Forms.ContextMenuStrip();
        tray.ContextMenuStrip.Items.Add("نمایش",null,(_,_)=>ShowApp());
        tray.ContextMenuStrip.Items.Add("قطع اتصال",null,async(_,_)=>{if(engine!=null)await Stop();else operation?.Cancel();});
        tray.ContextMenuStrip.Items.Add("خروج",null,(_,_)=>{exiting=true;Close();});
        Closing+=(_,e)=>{
            if(!exiting&&Tray.IsChecked==true){e.Cancel=true;Hide();return;}
            if(engine!=null){
                e.Cancel=true;exiting=true;timer.Stop();
                Dispatcher.BeginInvoke(new Action(async ()=>{await Stop();Close();}));return;
            }
            exiting=true;operation?.Cancel();timer.Stop();
        };
        StateChanged+=(_,_)=>{if(WindowState==WindowState.Minimized&&Tray.IsChecked==true)Hide();};
        timer.Tick+=async(_,_)=>await Tick();
        Loaded+=async(_,_)=>{
            if(smoke){
                account=new Plan("mock","active",21,30,Store.Now+600);
                rows=[new("Frankfurt","VLESS","test"),new("IPv4","MASQUE","",Store.Config["warp"]![0])];
                Bind(rows[0]);Draw();UpdateLayout();
                if(Servers.Items.Count!=2||Bar.ActualWidth<=0)Application.Current.Shutdown(1);
                else{exiting=true;Close();}
                return;
            }
            timer.Start();Ui();
            _=Update(false);
            if(LinkValue!=""){
                Edit.Visibility=Visibility.Collapsed;
                await Refresh(LinkValue,true);
                if(auto&&Auto.IsChecked==true&&Row!=null&&account?.Active==true)await Start();
            }else _=LoadSettings();
        };
    }
    void ShowApp(){Show();WindowState=WindowState.Normal;Activate();}
    static void BrowseTo(string url)=>Process.Start(new ProcessStartInfo(url){UseShellExecute=true});
    void Browse(object s,RoutedEventArgs e){try{BrowseTo((string)((Button)s).Tag);}catch{Message.Text="مرورگر باز نشد";}}
    void Mode(object s,RoutedEventArgs e){if(FilterBox!=null)FilterBox.Visibility=Tun.IsChecked==true?Visibility.Visible:Visibility.Collapsed;}
    void AutoClick(object s,RoutedEventArgs e){
        try{Win.Startup(Auto.IsChecked==true);}catch{Auto.IsChecked=false;Message.Text="ثبت شروع خودکار ناموفق بود";}
    }
    void TrayClick(object s,RoutedEventArgs e){Store.State["tray"]=Tray.IsChecked==true?"1":"";Store.Save();}
    void PasteClick(object s,RoutedEventArgs e){try{Link.Password=Store.Clean(Clipboard.GetText());}catch{Message.Text="کلیپ‌بورد در دسترس نیست";}}
    void QrClick(object s,RoutedEventArgs e){
        var pick=new OpenFileDialog{Filter="QR |*.png;*.jpg;*.jpeg;*.bmp"};
        if(pick.ShowDialog()!=true)return;
        try{
            using var b=new System.Drawing.Bitmap(pick.FileName);
            if((long)b.Width*b.Height>20000000)throw new InvalidDataException();
            using var image=new System.Drawing.Bitmap(b.Width,b.Height,System.Drawing.Imaging.PixelFormat.Format32bppArgb);
            using(var g=System.Drawing.Graphics.FromImage(image)){g.Clear(System.Drawing.Color.White);g.DrawImageUnscaled(b,0,0);}
            var data=image.LockBits(new(0,0,b.Width,b.Height),System.Drawing.Imaging.ImageLockMode.ReadOnly,image.PixelFormat);
            var pixels=new byte[b.Width*b.Height*4];
            System.Runtime.InteropServices.Marshal.Copy(data.Scan0,pixels,0,pixels.Length);image.UnlockBits(data);
            var result=new ZXing.BarcodeReaderGeneric{AutoRotate=true}.Decode(pixels,b.Width,b.Height,ZXing.RGBLuminanceSource.BitmapFormat.BGRA32);
            string raw=Store.Clean(result?.Text??"");
            if(!Store.Valid(raw))throw new InvalidDataException();
            Link.Password=raw;Message.Text="برای تأیید، دریافت اشتراک را بزن";
        }catch{Link.Clear();Message.Text="تصویر QR اشتراک معتبر پیدا نشد";}
    }
    void ChangeClick(object s,RoutedEventArgs e){
        Edit.Visibility=Edit.IsVisible?Visibility.Collapsed:Visibility.Visible;
        Link.Clear();Ui();
    }
    async void Key(object s,System.Windows.Input.KeyEventArgs e){if(e.Key==System.Windows.Input.Key.Enter&&!busy)await Refresh(Store.Clean(Link.Password),true);}
    async void ImportClick(object s,RoutedEventArgs e)=>await Refresh(Store.Clean(Link.Password),true);
    async void SyncClick(object s,RoutedEventArgs e)=>await Refresh(LinkValue,true);
    void SelectRow(object s,SelectionChangedEventArgs e){if(Chosen!=null)Ui();}
    void Bind(Profile? prefer){
        Servers.ItemsSource=null;Servers.ItemsSource=rows;
        Servers.SelectedItem=rows.FirstOrDefault(x=>Id(x)==(prefer==null?Store.Get("selected"):Id(prefer)))??
            rows.FirstOrDefault(x=>x.Name==prefer?.Name&&x.Type==prefer.Type)??rows.FirstOrDefault();
        Count.Text="سرورها   "+rows.Count;Empty.Visibility=rows.Count>0?Visibility.Collapsed:Visibility.Visible;
    }
    void Ui(){
        bool on=engine!=null;
        Connect.Content=on?"قطع اتصال":operation!=null?"لغو":"اتصال";
        Connect.Background=on?Red:Blue;
        Connect.IsEnabled=operation!=null||(!busy&&(on||Row!=null&&account?.Active==true&&!Edit.IsVisible));
        Servers.IsEnabled=Modes.IsEnabled=!on&&!busy;
        Sync.IsEnabled=!busy&&LinkValue!="";
        Change.Visibility=LinkValue!=""?Visibility.Visible:Visibility.Collapsed;
        Change.Content=Edit.IsVisible?"لغو":"تغییر اشتراک";
        Change.IsEnabled=Edit.IsEnabled=!busy&&!on;
        Test.IsEnabled=testing||(!busy&&!on&&rows.Count>0&&account?.Active==true);
        Test.Content=testing?"توقف تست":"تست پینگ";
        Chosen.Text=(engine?.Row??Row)?.Name??"انتخاب سرور";
        if(!on){Health.Content=operation!=null?"در حال بررسی…":"قطع";Health.Foreground=normal;}
    }
    void Draw(){
        if(account is not {} p)return;
        Paid.Text=Size(p.Main);Warp.Text=Size(Store.Warp(p.Id));
        LabelWarp.Text=Store.Config["warpLabel"]?.ToString()??"وارپ";
        long left=Math.Max(0,p.Limit-p.Used);
        bool low=p.Limit>0&&left<=p.Limit/10;
        Total.Text="مجموع مصرف   "+Size(p.Used)+(p.Limit>0?"  از  "+Size(p.Limit):"");
        LeftText.Text=!p.Active?"اشتراک غیرفعال یا تمام شده":p.Limit==0?"حجم نامحدود":"باقی‌مانده   "+Size(left);
        Days.Text=p.Expire==0?"زمان نامحدود":Math.Max(0,(p.Expire-Store.Now+86399)/86400)+" روز";
        Days.Foreground=p.Expire!=0&&p.Expire-Store.Now<=259200?Red:normal;
        LeftText.Foreground=low||!p.Active?Red:Blue;
        Fill.Width=p.Limit>0?Bar.ActualWidth*Math.Clamp((double)p.Used/p.Limit,0,1):0;
        Fill.Background=low?Red:gradient;
        Meter.Text=string.IsNullOrEmpty(Store.Config["meterUrl"]?.ToString())?"مصرف وارپ روی این دستگاه":"شمارندهٔ مشترک";
    }
    async Task LoadSettings(){
        await Store.Settings();
        var n=Store.Config["notice"];var text=n?["text"]?.ToString()??"";
        long.TryParse(n?["until"]?.ToString(),out long until);
        Notice.Text=text;Notice.Visibility=text!=""&&(until==0||until>Store.Now)?Visibility.Visible:Visibility.Collapsed;
    }
    async Task<bool> Refresh(string link,bool full){
        if(busy||exiting)return false;
        if(!Store.Valid(link)){Message.Text="فقط لینک اشتراک vmessprotocol پذیرفته می‌شه";return false;}
        busy=true;Ui();Message.Text="در حال بررسی اشتراک…";
        bool same=link==LinkValue;
        try{
            if(full)await LoadSettings();
            var plan=await Store.Account(link);
            if(same){
                account=plan;lastOk=Store.Now;verifyAt=lastOk+285;
                if(!plan.Active)await Stop();
            }
            if(!plan.Active){Message.Text="حجم یا زمان اشتراک تمام شده یا اشتراک غیرفعاله";return false;}
            if(full){
                var list=await Store.Servers(link);
                var previous=same?Row:null;
                Store.State["link"]=link;Store.Save();rows=list;Bind(previous);
                Link.Clear();Edit.Visibility=Visibility.Collapsed;
                Last.Text="آخرین بروزرسانی   "+DateTime.Now.ToString("HH:mm");
                syncAt=Store.Now+3600;
            }
            account=plan;lastOk=Store.Now;verifyAt=lastOk+285;
            Message.Text="";return plan.Active;
        }catch(Exception ex){
            bool deny=ex is HttpRequestException {StatusCode:HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden or HttpStatusCode.Gone or HttpStatusCode.NotFound} or InvalidDataException or JsonException;
            if(same&&deny){
                await Stop();account=null;rows.Clear();Bind(null);
                Paid.Text=Warp.Text=Days.Text=Total.Text="—";LeftText.Text="اعتبار اشتراک را بررسی کن";Fill.Width=0;
            }
            Message.Text=deny?"اعتبار لینک یا پاسخ اشتراک را بررسی کن":"دریافت اشتراک یا آمار ناموفق بود. اینترنت را بررسی کن.";
            verifyAt=Store.Now+60;if(full)syncAt=Store.Now+300;
            return false;
        }finally{busy=false;Draw();Ui();}
    }
    async void TestClick(object s,RoutedEventArgs e){
        if(testing){operation?.Cancel();return;}
        if(!await Refresh(LinkValue,false)||exiting)return;
        testing=busy=true;
        using var c=operation=new CancellationTokenSource();Ui();
        using var pool=new SemaphoreSlim(4);using var warp=new SemaphoreSlim(1);
        try{
            foreach(var row in rows){row.Ping="…";row.Rank=int.MaxValue;}
            Servers.Items.Refresh();
            await Task.WhenAll(rows.Select(async row=>{
                var gate=row.Warp==null?pool:warp;
                await gate.WaitAsync(c.Token);
                try{
                    if(account?.Active!=true)return;
                    using var core=new Engine(row);
                    await core.Open(false,"",c.Token);
                    var ms=await core.Ping(c.Token);
                    if(ms>0){row.Ping=ms+" ms";row.Rank=ms;}else row.Ping="بی‌پاسخ";
                }catch{row.Ping=c.IsCancellationRequested?"—":"بی‌پاسخ";}
                finally{gate.Release();Servers.Items.Refresh();}
            }));
        }catch(OperationCanceledException){}
        finally{
            foreach(var r in rows.Where(r=>r.Ping=="…"))r.Ping="—";
            var previous=Row;rows=rows.OrderBy(x=>x.Rank).ToList();Bind(previous);
            testing=busy=false;operation=null;Ui();
        }
    }
    async void ConnectClick(object s,RoutedEventArgs e){
        if(operation!=null){operation.Cancel();return;}
        if(engine!=null)await Stop();else await Start();
    }
    async Task Start(){
        if(Row is not {} row||engine!=null||!await Refresh(LinkValue,false)||exiting)return;
        busy=true;using var c=operation=new CancellationTokenSource();Ui();
        var next=new Engine(row);bool tun=Tun.IsChecked==true;
        try{
            await next.Open(tun,Filter.Text,c.Token);
            c.Token.ThrowIfCancellationRequested();
            if(account?.Active!=true)throw new IOException();
            if(!tun)Win.Enable(next.Port);
            retryAt=Math.Max(retryAt,Store.Now+10);
            Store.State["selected"]=Id(row);Store.State["tun"]=tun?"1":"";Store.State["filter"]=Filter.Text;Store.Save();
            started=Store.Now;rateAt=Environment.TickCount64;errors=failures=0;engine=next;
            Health.Content="متصل · بررسی…";_ = Probe();
        }catch(Exception ex){
            next.Dispose();Win.Restore();
            Message.Text=c.IsCancellationRequested?"":ex is InvalidOperationException?ex.Message:"اتصال ناموفق بود. یک سرور دیگر را تست کن.";
        }finally{busy=false;operation=null;Ui();}
    }
    async Task CountBytes(Engine core){
        await countLock.WaitAsync();
        try{
            var (up,down)=await core.Delta();
            var now=Environment.TickCount64;var elapsed=Math.Max(1,now-rateAt);rateAt=now;
            if(core.Row.Warp!=null&&account is {} p&&up+down>0){
                var key="own"+p.Id;Store.State[key]=checked(Store.Num(key)+up+down);Store.Save();
            }
            Traffic.Text=$"↓ {Size(down*1000/elapsed)}/s    ↑ {Size(up*1000/elapsed)}/s    {TimeSpan.FromSeconds(Math.Max(0,Store.Now-started)):hh\\:mm\\:ss}";
        }finally{countLock.Release();}
    }
    async Task Stop(){
        var old=engine;if(old==null)return;
        var prior=busy;busy=true;engine=null;Ui();
        try{
            Win.Restore();
            if(old.Alive)await CountBytes(old);
        }catch{Message.Text="تنظیم پراکسی ویندوز را بررسی کن";}
        finally{
            old.Dispose();Traffic.Text="↓ 0 KB/s      ↑ 0 KB/s     00:00:00";
            busy=prior;Draw();Ui();
        }
        if(account!=null){
            var report=Send(account.Id);
            if(exiting)await Task.WhenAny(report,Task.Delay(2500));
        }
    }
    async Task Send(string id){try{await Store.Report(id);}catch{Message.Text="ارسال آمار در بررسی بعدی تکرار می‌شه";}}
    async void HealthClick(object s,RoutedEventArgs e)=>await Probe();
    async Task Probe(){
        if(pinging||engine is not {} current)return;
        pinging=true;Health.Content="متصل · تست…";int ms=-1;
        try{ms=await current.Ping(CancellationToken.None);}catch{}finally{pinging=false;}
        if(engine!=current)return;
        Health.Content=ms>0?"متصل   "+ms+" ms":"بدون پاسخ اینترنت";
        Health.Foreground=ms<0?Red:ms>350?Brushes.DarkGoldenrod:Brushes.SeaGreen;
        failures=ms<0?failures+1:0;pingAt=Store.Now+(ms<0?15:45);
    }
    async Task Tick(){
        if(exiting||polling)return;
        polling=true;
        try{
            Draw();
            if(engine is {} current){
                try{if(!current.Alive)throw new IOException();await CountBytes(current);errors=0;}catch{errors++;}
                if(engine!=current)return;
                if(account?.Active!=true||Store.Now-lastOk>=1800||errors>=3){
                    await Stop();Message.Text="اتصال متوقف شد. وضعیت اشتراک و شبکه را بررسی کن.";return;
                }
                if(!busy&&(!current.Alive||failures>=3)&&Store.Now>=retryAt){
                    retryAt=Store.Now+120;await Stop();await Start();return;
                }
                if(Store.Now>=pingAt)_=Probe();
            }
            if(!busy&&LinkValue!=""&&!Edit.IsVisible&&(Store.Now>=syncAt||engine!=null&&Store.Now>=verifyAt))_=Refresh(LinkValue,Store.Now>=syncAt);
            if(Store.Now>=checkAt&&!checking)_=Update(false);
        }catch{await Stop();Message.Text="خواندن وضعیت اتصال ناموفق بود";}
        finally{polling=false;}
    }
    public void Dispose(){
        timer.Stop();operation?.Cancel();
        try{Win.Restore();}finally{engine?.Dispose();tray.Dispose();}
    }
}
