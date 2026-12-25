using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Principal;

namespace VM;

static class Win
{
    const string Key=@"Software\Microsoft\Windows\CurrentVersion\Internet Settings";
    const string Run=@"Software\Microsoft\Windows\CurrentVersion\Run";
    [DllImport("wininet.dll")]static extern bool InternetSetOption(IntPtr h,int op,IntPtr buffer,int size);
    static void Notify(){InternetSetOption(0,39,0,0);InternetSetOption(0,37,0,0);}
    public static void Enable(int port){
        using var k=Registry.CurrentUser.OpenSubKey(Key,true)!;
        if((int?)k.GetValue("ProxyEnable")==1 || !string.IsNullOrEmpty(k.GetValue("AutoConfigURL") as string))
            throw new InvalidOperationException("پراکسی قبلی ویندوز را ابتدا خاموش کن");
        Store.State["prior"]=k.GetValue("ProxyServer") as string;
        Store.State["owned"]="127.0.0.1:"+port;
        Store.Save();
        k.SetValue("ProxyServer",Store.Get("owned"));k.SetValue("ProxyEnable",1);Notify();
    }
    public static void Restore(){
        if(Store.Get("owned")=="")return;
        using var k=Registry.CurrentUser.OpenSubKey(Key,true)!;
        if(k.GetValue("ProxyServer") as string==Store.Get("owned")){
            k.SetValue("ProxyEnable",0);
            if(Store.State["prior"]==null)k.DeleteValue("ProxyServer",false);
            else k.SetValue("ProxyServer",Store.Get("prior"));
            Notify();
        }
        Store.State.Remove("owned"); Store.Save();
    }
    public static bool Admin=>new WindowsPrincipal(WindowsIdentity.GetCurrent()).IsInRole(WindowsBuiltInRole.Administrator);
    public static void Startup(bool on){
        using var k=Registry.CurrentUser.CreateSubKey(Run);
        if(on)k.SetValue("vmessprotocol","\""+Environment.ProcessPath+"\" --auto");
        else k.DeleteValue("vmessprotocol",false);
        Store.State["auto"]=on?"1":"";Store.Save();
    }
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]static extern IntPtr CreateJobObject(IntPtr attributes,string? name);
    [DllImport("kernel32.dll")]static extern bool SetInformationJobObject(IntPtr job,int type,IntPtr data,int size);
    [DllImport("kernel32.dll")]public static extern bool AssignProcessToJobObject(IntPtr job,IntPtr process);
    public static readonly IntPtr Job=CreateJobObject(0,null);
    public static void Init(){
        // JOBOBJECT_EXTENDED_LIMIT_INFORMATION on x64. Kill cores on UI process termination.
        var buf=Marshal.AllocHGlobal(144);
        try{
            Marshal.Copy(new byte[144],0,buf,144);Marshal.WriteInt32(buf,16,0x2000);
            if(!SetInformationJobObject(Job,9,buf,144))throw new IOException();
        }finally{Marshal.FreeHGlobal(buf);}
    }
}

sealed class Engine:IDisposable
{
    public readonly Profile Row;
    readonly List<Process> children=[];
    readonly List<string> dirs=[];
    readonly HttpClient api=new(new HttpClientHandler{UseProxy=false}){Timeout=TimeSpan.FromSeconds(4)};
    public int Port {get;private set;}
    public bool Alive=>children.Count>0 && children.All(p=>!p.HasExited);
    public Engine(Profile row){Row=row;}
    static int Free(){
        using var l=new TcpListener(IPAddress.Loopback,0);l.Start();return ((IPEndPoint)l.LocalEndpoint).Port;
    }
    Process Start(string exe,string dir,params string[] args){
        var psi=new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory,exe+".exe")){
            CreateNoWindow=true,UseShellExecute=false,WorkingDirectory=dir,RedirectStandardInput=true,
            RedirectStandardOutput=true,RedirectStandardError=true,StandardInputEncoding=new UTF8Encoding(false)};
        foreach(var a in args)psi.ArgumentList.Add(a);
        var p=Process.Start(psi)??throw new IOException();children.Add(p);
        if(!Win.AssignProcessToJobObject(Win.Job,p.Handle))throw new IOException();
        if(Environment.GetCommandLineArgs().Contains("--check")){
            p.OutputDataReceived+=(_,e)=>{if(e.Data!=null)File.AppendAllText("test-core.log",e.Data+"\n");};
        }
        p.BeginOutputReadLine();p.BeginErrorReadLine();return p;
    }
    public static string[] Args(JsonNode w,int port){
        string Read(string k)=>w[k]?.ToString().Trim()??"";
        var ip=Read("ip");var trans=Read("transport");var sni=Read("sni");var peer=Read("endpoint");
        if(ip is not ("v4" or "v6" or "both")||trans is not ("h2" or "h3")||Read("fingerprint")!="chrome")throw new InvalidDataException();
        List<string> a=["--masque","--"+trans,"--ip",ip,"--scan","balanced","--bind","127.0.0.1:"+port,"--log-level","warn"];
        if(sni!="auto"){
            if(Uri.CheckHostName(sni)!=UriHostNameType.Dns || sni.StartsWith('-')) throw new InvalidDataException();
            a.AddRange(["--masque-sni",sni]);
        }
        if(peer!=""){
            if(!IPEndPoint.TryParse(peer,out var ep)||ep.Port==0||IPAddress.IsLoopback(ep.Address))throw new InvalidDataException();
            a.AddRange([trans=="h2"?"--h2-peer":"--peer",ep.ToString()]);
        }
        return a.ToArray();
    }
    public async Task Open(bool tun,string filter,CancellationToken ct){
        if(tun&&!Win.Admin)throw new InvalidOperationException("برای TUN برنامه را با Run as administrator باز کن");
        int warp=0;
        if(Row.Warp!=null){
            warp=Free();
            var p=Start("aether",Store.Dir,Args(Row.Warp,warp));p.StandardInput.Close();
            using var budget=CancellationTokenSource.CreateLinkedTokenSource(ct);
            budget.CancelAfter(TimeSpan.FromSeconds(75));
            while(!p.HasExited){
                using var socket=new TcpClient();
                try{await socket.ConnectAsync(IPAddress.Loopback,warp,budget.Token);break;}
                catch(SocketException){await Task.Delay(350,budget.Token);}
            }
            if(p.HasExited)throw new IOException();
        }
        Port=await Launch(warp,false,"",ct);
        // A second router keeps excluded apps and tunnel transport out of the byte counter.
        if(tun)await Launch(Port,true,filter,ct);
    }
    async Task<int> Launch(int socks,bool tun,string filter,CancellationToken ct){
        string dir=Path.Combine(Store.Dir,"core-"+Guid.NewGuid().ToString("N"));dirs.Add(dir);Directory.CreateDirectory(dir);
        int control=Free(),port=Free();while(port==control)port=Free();
        string key=Convert.ToHexString(RandomNumberGenerator.GetBytes(32));
        var client=tun?new HttpClient(new HttpClientHandler{UseProxy=false}){Timeout=TimeSpan.FromSeconds(3)}:api;
        client.BaseAddress=new Uri("http://127.0.0.1:"+control+"/");
        client.DefaultRequestHeaders.Authorization=new("Bearer",key);
        var config=new Dictionary<string,object>{
            ["allow-lan"]=false,["bind-address"]="127.0.0.1",["mode"]="rule",["log-level"]="error",
            ["external-controller"]="127.0.0.1:"+control,["secret"]=key,["ipv6"]=true,
            ["profile"]=new Dictionary<string,bool>{{"store-selected",false}}
        };
        if(!tun)config["mixed-port"]=port;
        string source=Path.Combine(dir,"node.txt");
        if(socks==0){
            File.WriteAllText(source,Convert.ToBase64String(Encoding.UTF8.GetBytes(Row.Link)));
            config["proxy-providers"]=new {plan=new {type="file",path="./node.txt"}};
            config["proxy-groups"]=new[]{new {name="VM_ROUTE",type="select",use=new[]{"plan"}}};
        }else config["proxies"]=new[]{new {name="VM_ROUTE",type="socks5",server="127.0.0.1",port=socks,udp=true}};
        List<string> rules=[];
        if(tun){
            config["tun"]=new Dictionary<string,object>{{"enable",true},{"stack","mixed"},{"auto-route",true},
                {"auto-detect-interface",true},{"dns-hijack",new[]{"any:53"}},{"device","vmessprotocol"}};
            config["dns"]=new Dictionary<string,object>{{"enable",true},{"enhanced-mode","fake-ip"},{"nameserver",new[]{"1.1.1.1","8.8.8.8"}}};
            config["find-process-mode"]="always";
            foreach(var exe in new[]{"mihomo.exe","vmessprotocol.exe","aether.exe"})rules.Add($"PROCESS-NAME,{exe},DIRECT");
            foreach(var exe in filter.Split(',',StringSplitOptions.RemoveEmptyEntries|StringSplitOptions.TrimEntries)){
                if(!Regex.IsMatch(exe,@"^[\w. -]+\.exe$",RegexOptions.IgnoreCase))throw new InvalidOperationException("نام برنامه را مانند chrome.exe وارد کن");
                rules.Add("PROCESS-NAME,"+exe+",VM_ROUTE");
            }
        }
        rules.Add(tun&&rules.Count>3?"MATCH,DIRECT":"MATCH,VM_ROUTE");config["rules"]=rules;
        var core=Start("mihomo",dir,"-d",dir,"-f","-");
        await core.StandardInput.WriteAsync(JsonSerializer.Serialize(config));core.StandardInput.Close();
        try{
            for(int i=0;i<70&&!core.HasExited;i++){
                await Task.Delay(120,ct);
                try{
                    var data=JsonNode.Parse(await client.GetStringAsync("proxies/VM_ROUTE",ct))!;
                    if(socks==0 && (data["all"] is not JsonArray all || all.Count==0 || string.IsNullOrEmpty(data["now"]?.ToString()) || data["now"]?.ToString()=="COMPATIBLE"))continue;
                    if(!tun){
                        using var ready=new TcpClient();
                        try{await ready.ConnectAsync(IPAddress.Loopback,port,ct);}catch(SocketException){continue;}
                    }
                    return port;
                }catch(HttpRequestException){}
            }
            throw new IOException("core unavailable");
        }finally{if(tun)client.Dispose();File.Delete(source);}
    }
    public async Task<int> Ping(CancellationToken token){
        using var h=new HttpClient(new HttpClientHandler{UseProxy=true,Proxy=new WebProxy("http://127.0.0.1:"+Port),AllowAutoRedirect=false}){Timeout=TimeSpan.FromSeconds(9)};
        var sw=Stopwatch.StartNew();
        using var r=await h.GetAsync("https://www.gstatic.com/generate_204",token);
        return r.StatusCode==HttpStatusCode.NoContent?Math.Max(1,(int)sw.ElapsedMilliseconds):-1;
    }
    long up,down;
    public async Task<(long up,long down)> Delta(){
        var snapshot=JsonNode.Parse(await api.GetStringAsync("connections"))!;
        long u=snapshot["uploadTotal"]!.GetValue<long>(),d=snapshot["downloadTotal"]!.GetValue<long>();
        var diff=(Math.Max(0,u-up),Math.Max(0,d-down));up=u;down=d;return diff;
    }
    public void Dispose(){
        api.Dispose();
        foreach(var p in children.AsEnumerable().Reverse()){
            try{if(!p.HasExited){p.Kill(true);p.WaitForExit(1500);}}catch{}p.Dispose();
        }
        children.Clear();
        foreach(var dir in dirs)try{Directory.Delete(dir,true);}catch{}
    }
}
