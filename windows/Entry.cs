using System.Windows;
namespace VM;
class Entry{
    [STAThread] public static int Main(string[] args){
        if(args.Contains("--check")){
            try{Check.Run().GetAwaiter().GetResult();return 0;}
            catch(Exception e){File.WriteAllText("check.txt",e.ToString());return 1;}
        }
        using var mutex=new Mutex(true,@"Local\vmessprotocol-win",out bool first);
        if(!first){MessageBox.Show("برنامه باز است. آیکن کنار ساعت را بررسی کن.");return 2;}
        try{
            Store.Load();Win.Init();Win.Restore();
            foreach(var d in Directory.GetDirectories(Store.Dir,"core-*"))
                if(Guid.TryParseExact(Path.GetFileName(d)[5..],"N",out _))try{Directory.Delete(d,true);}catch{}
            var app=new Application();
            using var main=new Main(args.Contains("--auto"),args.Contains("--smoke"));
            return app.Run(main);
        }catch(Exception e){
            if(args.Contains("--smoke"))File.WriteAllText("check.txt",e.ToString());
            else MessageBox.Show("اجرای برنامه ناموفق بود. دسترسی پوشه و حساب کاربری را بررسی کن.");
            return 1;
        }
    }
}
