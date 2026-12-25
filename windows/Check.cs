using System.Net.Sockets;
namespace VM;
static class Check
{
    static void Require(bool ok){if(!ok)throw new Exception("check failed");}
    public static async Task Run(){
        Store.Load();Win.Init();
        string url="https://marzbanpanel.cdncloudfare.com:8880/sub/test.secret";
        Require(Store.Valid(url)&&!Store.Valid(url+"/info")&&!Store.Valid(url.Replace("8880","443")));
        var p=Store.Parse(url,"""{"status":"active","used_traffic":7,"data_limit":10,"expire":null}""");
        Require(p.Active);Store.State["own"+p.Id]=3L;Require(!p.Active);
        var rows=Store.Profiles("vless://11111111-1111-4111-8111-111111111111@127.0.0.1:443?security=none&type=tcp#Local");
        Require(rows.Count==1 && rows[0].Name=="Local");
        foreach(var w in Store.Config["warp"]!.AsArray())Require(Engine.Args(w!,5555).Contains("--h2"));
        using var cts=new CancellationTokenSource(TimeSpan.FromSeconds(30));
        using(var core=new Engine(rows[0])){
            await core.Open(false,"",cts.Token);await core.Delta();
        }
        // End-to-end local HTTP through the mixed listener and a loopback SOCKS server.
        using var server=new TcpListener(IPAddress.Loopback,0);server.Start();
        var port=((IPEndPoint)server.LocalEndpoint).Port;
        var service=Task.Run(async ()=>{
            using var socket=await server.AcceptTcpClientAsync(cts.Token);
            var s=socket.GetStream();
            async Task<byte[]> Read(int n){var buf=new byte[n];await s.ReadExactlyAsync(buf,cts.Token);return buf;}
            var greeting=await Read(2);await Read(greeting[1]);await s.WriteAsync(new byte[]{5,0});
            var request=await Read(4);
            await Read(request[3] switch{1=>4,4=>16,_=>(await Read(1))[0]});await Read(2);
            await s.WriteAsync(new byte[]{5,0,0,1,127,0,0,1,12,12});
            using var reader=new StreamReader(s,leaveOpen:true);
            while(!string.IsNullOrEmpty(await reader.ReadLineAsync(cts.Token))){}
            await s.WriteAsync(Encoding.ASCII.GetBytes("HTTP/1.1 200 OK\r\nContent-Length: 5\r\nConnection: close\r\n\r\nhello"));
            socket.Client.Shutdown(SocketShutdown.Send);
            await Task.Delay(400);
        });
        using var mock=new Engine(new Profile("test","socks5","socks5://127.0.0.1:"+port+"#demo"));
        await mock.Open(false,"",cts.Token);
        using var client=new HttpClient(new HttpClientHandler{Proxy=new WebProxy("http://127.0.0.1:"+mock.Port)});
        try{
            Require(await client.GetStringAsync("http://192.0.2.1/test",cts.Token)=="hello");
        }catch{
            if(service.IsFaulted)await service;
            throw;
        }
        await service;
        await Task.Delay(1200);
        var delta=await mock.Delta();Require(delta.up>0 && delta.down>0);
    }
}
