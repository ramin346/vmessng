import static com.v2ray.ang.brand.Policy.*;
class Check {
    public static void main(String[] args) {
        String u = "https://marzbanpanel.cdncloudfare.com:8880/sub/sample.test";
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
