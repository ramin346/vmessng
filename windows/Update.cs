using System.Windows;
namespace VM;
public partial class Main
{
    const string Base="https://github.com/ramin346/vmessng/releases/download/";
    const string Current="windows-v1.0.0-beta.1";
    (string tag,string name,string hash)? update;
    static long Rank(string tag){
        var m=Regex.Match(tag,@"\Awindows-v(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?:-beta\.(\d{1,3}))?\z");
        if(!m.Success)return -1;
        long n=0;for(int i=1;i<=3;i++)n=n*1000+int.Parse(m.Groups[i].Value);
        return n*1001+(m.Groups[4].Success?int.Parse(m.Groups[4].Value):1000);
    }
    async void UpdateClick(object s,RoutedEventArgs e)=>await Update(true);
    async Task Update(bool manual){
        if(checking)return;
        checking=true;Upgrade.IsEnabled=false;checkAt=Store.Now+21600;
        try{
            if(update is null){
                var list=JsonNode.Parse(await Store.Net.GetStringAsync("https://api.github.com/repos/ramin346/vmessng/releases?per_page=40"))!.AsArray();
                long best=Rank(Current);
                foreach(var rel in list){
                    string tag=rel!["tag_name"]!.ToString();
                    if(Rank(tag)<=best||rel["draft"]!.GetValue<bool>())continue;
                    string name="vmessprotocol-"+tag+"-setup.exe";
                    var a=rel["assets"]!.AsArray().FirstOrDefault(x=>x!["name"]!.ToString()==name);
                    var digest=a?["digest"]?.ToString()??"";
                    if(!Regex.IsMatch(digest,"^sha256:[0-9a-f]{64}$"))continue;
                    best=Rank(tag);update=(tag,name,digest[7..]);
                }
            }
            if(update is not {} u){if(manual)Message.Text="برنامه به‌روز است";return;}
            Upgrade.Content="دریافت نسخه جدید";
            if(!manual)return;
            if(engine!=null||busy){Message.Text="برای نصب ابتدا اتصال یا تست را متوقف کن";return;}
            if(MessageBox.Show("نسخهٔ نصبی "+u.tag+" دریافت و اجرا شود؟","vmessprotocol",MessageBoxButton.YesNo)!=MessageBoxResult.Yes)return;
            using var http=new HttpClient{Timeout=TimeSpan.FromMinutes(8),MaxResponseContentBufferSize=250_000_000};
            var bytes=await http.GetByteArrayAsync(Base+u.tag+"/"+u.name);
            if(Convert.ToHexStringLower(SHA256.HashData(bytes))!=u.hash)throw new IOException();
            if(engine!=null||busy||exiting)return;
            var file=Path.Combine(Store.Dir,u.name);
            File.WriteAllBytes(file,bytes);
            Process.Start(new ProcessStartInfo(file){UseShellExecute=true});exiting=true;Close();
        }catch{if(manual)Message.Text="بروزرسانی در دسترس نیست";}
        finally{checking=false;Upgrade.IsEnabled=true;}
    }
}
