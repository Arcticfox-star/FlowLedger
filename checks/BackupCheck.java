package dev.flowledger;
import java.util.Arrays;
public class BackupCheck {
    public static void main(String[] args)throws Exception{
        byte[] data="{账本：-123.45}".getBytes("UTF-8");
        String pass="demo-long-test-123";
        byte[] enc=BackupCodec.seal(data,pass.toCharArray());
        assert Arrays.equals(data,BackupCodec.open(enc,pass.toCharArray()));
        assert !Arrays.equals(enc,BackupCodec.seal(data,pass.toCharArray()));
        try {BackupCodec.open(enc,"incorrect-password".toCharArray());throw new AssertionError();}
        catch(javax.crypto.AEADBadTagException expected){}
        enc[enc.length-1]^=1;
        try {BackupCodec.open(enc,pass.toCharArray());throw new AssertionError();}
        catch(javax.crypto.AEADBadTagException expected){}
        System.out.println("Backup roundtrip, randomized export and rejection of wrong passwords and damaged files OK");
    }
}
