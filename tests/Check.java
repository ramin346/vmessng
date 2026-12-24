import com.v2ray.ang.brand.SubFormat;
import static com.v2ray.ang.brand.Policy.*;
class Check {
    public static void main(String[] args) {
        String u = "https://marzbanpanel.cdncloudfare.com:8880/sub/sample.test";
        String line = "vless://example.test:443#test";
        assert SubFormat.decode("\uFEFF"+line+"\r\n").equals(line);
        for (java.util.Base64.Encoder enc : new java.util.Base64.Encoder[]{
                java.util.Base64.getEncoder(), java.util.Base64.getUrlEncoder().withoutPadding()}) {
            String data = enc.encodeToString((line+"\n"+line).getBytes());
            assert SubFormat.decode(data.substring(0,6)+"\r\n"+data.substring(6)).equals(line+"\n"+line);
        }
        assert SubFormat.decode("!@#").isEmpty();
        assert SubFormat.expiry("2030-01-01 00:00:00") == 1893456000L;
        assert SubFormat.expiry("2030-01-01T03:30:00+03:30") == 1893456000L;
        assert SubFormat.expiry("2030-01-01T00:00:00.123Z") == 1893456000L;
        assert SubFormat.expiry("1893456000000") == 1893456000L;
        assert SubFormat.expiry("1893456000") == 1893456000L;
        assert SubFormat.slashOnly(u,u+"/");
        assert !SubFormat.slashOnly(u,u.replace(".com",".com.evil")+"/");
        assert !SubFormat.slashOnly(u,u+"/other");
        assert !SubFormat.slashOnly(u,u.replace("https","http")+"/");
        assert valid(u);
        for (String bad : new String[]{u+"?x=1",u+"#frag",u+"/info",u+"%2f",u+"/../abc",
                u.replace("https","http"),u.replace(".com",".com.evil"),u.replace("8880","443"),
                u.replace("://","://user@"),u.replace("sub","dashboard"),null}) assert !valid(bad);
        assert active("active",1,2,12,11);
        assert active("active",2,0,0,99);
        assert !active("active",2,2,0,99);
        assert !active("active",0,2,99,99);
        for (String s : new String[]{"expired","disabled","limited","on_hold",""}) assert !active(s,0,0,0,1);
        assert grace(1,1800000,0,2);
        assert !grace(1,1800001,0,2);
        assert !grace(1,20,2,2);
        assert !grace(100,50,0,2);
        System.out.println("Policy checks passed");
    }
}
