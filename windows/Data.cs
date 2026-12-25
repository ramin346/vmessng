global using System;
global using System.IO;
global using System.Collections.Generic;
global using System.Linq;
global using System.Net;
global using System.Net.Http;
global using System.Text;
global using System.Text.Json;
global using System.Text.Json.Nodes;
global using System.Text.RegularExpressions;
global using System.Diagnostics;
global using System.Security.Cryptography;
global using System.Threading;
global using System.Threading.Tasks;
global using Microsoft.Win32;
using System.Globalization;
using System.Net.Http.Json;

namespace VM;

record Profile(string Name,string Type,string Link,JsonNode? Warp=null)
{
    public string Detail => Warp?["subtitle"]?.ToString() ?? Type;
    public string Ping {get;set;}="—";
    public int Rank {get;set;}=int.MaxValue;
    public override string ToString()=>Name;
}
record Plan(string Id,string Status,long Main,long Limit,long Expire)
{
    public long Used => checked(Main+Store.Warp(Id));
    public bool Active => Status=="active" && Main>=0 && (Limit==0 || Used<Limit) &&
        (Expire==0 || Expire>Store.Now);
}

static class Store
{
    public static readonly string Dir=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"vmessprotocol","state");
    public static long Now=>DateTimeOffset.UtcNow.ToUnixTimeSeconds();
    public static string Hash(string text)=>Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(text)));
    public static JsonObject State=new();
    public static JsonNode Config=JsonNode.Parse(typeof(Store).Assembly.GetManifestResourceStream("defaults.json")!)!;
    public static string Get(string k)=>State[k]?.ToString()??"";
    public static long Num(string k)=>State[k]?.GetValue<long>()??0;
    public static long Warp(string id)=>checked(Num("own"+id)+Num("others"+id));
    public static void Load(){
        Directory.CreateDirectory(Dir);
        var file=Path.Combine(Dir,"state.bin");
        if(File.Exists(file)) State=JsonNode.Parse(ProtectedData.Unprotect(File.ReadAllBytes(file),null,DataProtectionScope.CurrentUser))!.AsObject();
        if(State["settings"] is {} s) Config=s.DeepClone();
    }
    public static void Save(){
        var file=Path.Combine(Dir,"state.bin");
        File.WriteAllBytes(file+".new",ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(State),null,DataProtectionScope.CurrentUser));
        File.Move(file+".new",file,true);
    }
    public static string Clean(string s)=>Regex.Replace(s,@"[\u200B\u200E\u200F\uFEFF]","").Trim().TrimEnd('/');
    public static bool Valid(string link)=>Regex.IsMatch(link,@"\Ahttps://marzbanpanel\.cdncloudfare\.com:8880/sub/[A-Za-z0-9._~-]{3,1024}\z")&&!link.Contains("..");
    static HttpClient Client(){
        var h=new HttpClient(new HttpClientHandler{AllowAutoRedirect=false,UseProxy=false}){Timeout=TimeSpan.FromSeconds(18),MaxResponseContentBufferSize=2097152};
        h.DefaultRequestHeaders.UserAgent.ParseAdd("v2rayNG/2.4.8");
        return h;
    }
    public static readonly HttpClient Net=Client();
    static async Task<string> Read(string link,string suffix){
        if(!Valid(link)) throw new InvalidDataException();
        var url=link+suffix;
        using var request=new HttpRequestMessage(HttpMethod.Get,url);
        request.Headers.Accept.ParseAdd(suffix is "/info" or "/raw"?"application/json":"*/*");
        using var r=await Net.SendAsync(request);
        if((int)r.StatusCode is >=300 and <400 && r.Headers.Location is {} to && new Uri(new Uri(url),to).AbsoluteUri==url+"/")
            return await Net.GetStringAsync(url+"/");
        return await r.EnsureSuccessStatusCode().Content.ReadAsStringAsync();
    }
    public static async Task Settings(){
        try{
            var raw=await Net.GetStringAsync("https://raw.githubusercontent.com/ramin346/vmessng/main/control/settings.json");
            var j=JsonNode.Parse(raw)!;
            if(raw.Length>32768 || j["warp"] is not JsonArray w || w.Count>12 || j["notice"] is not JsonObject) return;
            Config=j; State["settings"]=j.DeepClone(); Save();
        }catch(HttpRequestException){}catch(TaskCanceledException){}catch(JsonException){}
    }
    static JsonNode Body(JsonNode j)=>j["body"]??j["data"]??j;
    public static Plan Parse(string link,string raw){
        var b=Body(JsonNode.Parse(raw)!);
        var j=b["user"]??b;
        foreach(var k in new[]{"used_traffic","data_limit","expire","status"}) if(!j.AsObject().ContainsKey(k))throw new InvalidDataException();
        long n=long.Parse(j["used_traffic"]!.ToString()),lim=long.Parse(j["data_limit"]?.ToString()??"0");
        long life=long.Parse(j["lifetime_used_traffic"]?.ToString()??n.ToString());
        var s=j["expire"]?.ToString()??"0";
        long expiry=long.TryParse(s,out var t)?(s.Length==13?t/1000:t):DateTimeOffset.Parse(s,CultureInfo.InvariantCulture,DateTimeStyles.AssumeUniversal).ToUnixTimeSeconds();
        if(n<0||lim<0||life<0||expiry<0)throw new InvalidDataException();
        return new(Hash(FormattableString.Invariant($"vm5:{Math.Max(0,life-n)}:{link}")),j["status"]!.ToString().Trim().ToLowerInvariant(),n,lim,expiry);
    }
    public static async Task<Plan> Account(string link){
        string raw;
        try{raw=await Read(link,"/info");}
        catch(HttpRequestException e) when(e.StatusCode is HttpStatusCode.NotFound or HttpStatusCode.MethodNotAllowed){raw=await Read(link,"/raw");}
        var p=Parse(link,raw);
        if(p.Active) await Report(p.Id);
        return p;
    }
    public static async Task Report(string id){
        var host=Config["meterUrl"]?.ToString().TrimEnd('/');
        if(string.IsNullOrEmpty(host))return;
        if(!Regex.IsMatch(host,@"\Ahttps://[a-zA-Z0-9.-]+\z"))throw new InvalidDataException();
        string device=Get("dev"+id);
        if(device==""){device=Guid.NewGuid().ToString("N");State["dev"+id]=device;Save();}
        using var r=await Net.PostAsJsonAsync(host+"/v1/report",new {account=id,device,bytes=Num("own"+id)});
        long other=JsonNode.Parse(await r.EnsureSuccessStatusCode().Content.ReadAsStringAsync())!["others"]!.GetValue<long>();
        State["others"+id]=Math.Max(Num("others"+id),other); Save();
    }
    static string Decode(string s){
        var v=Regex.Replace(s,@"\s","").Replace('-','+').Replace('_','/');
        return Encoding.UTF8.GetString(Convert.FromBase64String(v.PadRight((v.Length+3)/4*4,'=')));
    }
    public static List<Profile> Profiles(string raw){
        var s=raw.Trim().TrimStart('\uFEFF');
        var result=new List<Profile>();
        if(!s.Contains("://")&&!s.StartsWith("[")&&!s.StartsWith("{"))try{s=Decode(s).Trim();}catch{return result;}
        if(s.StartsWith("[")||s.StartsWith("{")){
            var root=JsonNode.Parse(s)!;
            if((root as JsonArray??Body(root)["links"] as JsonArray) is not {} links)return result;
            s=string.Join("\n",links.Select(x=>x?.ToString()));
        }
        foreach(var line in s.Split('\n',StringSplitOptions.TrimEntries|StringSplitOptions.RemoveEmptyEntries).Distinct().Take(500)){
            if(!Regex.IsMatch(line,@"^(vless|vmess|ss|trojan|hysteria2|hy2)://")||line.Length>16384||line.Any(char.IsControl))continue;
            var type=line.Split(':')[0].ToUpperInvariant();
            string name="";
            try{
                if(line.Contains('#'))name=Uri.UnescapeDataString(line[(line.IndexOf('#')+1)..]);
                else if(type=="VMESS")name=JsonNode.Parse(Decode(line[8..]))?["ps"]?.ToString()??"";
            }catch{}
            result.Add(new(string.IsNullOrWhiteSpace(name)?type+" "+(result.Count+1):name,type,line));
        }
        return result;
    }
    public static async Task<List<Profile>> Servers(string link){
        List<Profile> rows=[];
        try{rows=Profiles(await Read(link,""));}catch(HttpRequestException e) when(e.StatusCode==HttpStatusCode.NotAcceptable){}
        if(rows.Count==0)rows=Profiles(await Read(link,"/links"));
        if(rows.Count==0)throw new InvalidDataException();
        foreach(var w in Config["warp"]!.AsArray().Reverse()){
            var title=w?["name"]?.ToString().Trim();
            if(title is {Length:>0 and <=32}) rows.Insert(0,new(title,"MASQUE","",w));
        }
        return rows;
    }
}
