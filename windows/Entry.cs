namespace VM;
class Entry{
    [STAThread] public static int Main(string[] args){
        try{Check.Run().GetAwaiter().GetResult();return 0;}
        catch(Exception e){File.WriteAllText("check.txt",e.ToString());return 1;}
    }
}
