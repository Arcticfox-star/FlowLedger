package dev.flowledger;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.*;
import java.security.*;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;

// Versioned file: FLB1 | 16-byte salt | 12-byte nonce | AES-GCM ciphertext and tag.
public final class BackupCodec {
    private static final byte[] MAGIC="FLB1".getBytes(StandardCharsets.US_ASCII);
    private static Cipher init(int mode, char[] password, byte[] header) throws GeneralSecurityException {
        if(password.length<10 || password.length>256) throw new IllegalArgumentException();
        PBEKeySpec spec=new PBEKeySpec(password,Arrays.copyOfRange(header,4,20),600000,256);
        byte[] key=null;
        try {
            key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,header,20,12));
            cipher.updateAAD(header);
            return cipher;
        } finally {
            spec.clearPassword();
            Arrays.fill(password,'\0');
            if(key!=null)Arrays.fill(key,(byte)0);
        }
    }
    public static byte[] seal(byte[] data,char[] password) throws GeneralSecurityException {
        byte[] header=new byte[32];
        new SecureRandom().nextBytes(header);
        System.arraycopy(MAGIC,0,header,0,4);
        byte[] enc=init(Cipher.ENCRYPT_MODE,password,header).doFinal(data);
        byte[] file=Arrays.copyOf(header,32+enc.length);
        System.arraycopy(enc,0,file,32,enc.length);
        return file;
    }
    public static byte[] open(byte[] data,char[] password) throws GeneralSecurityException {
        if(data.length<48 || !Arrays.equals(MAGIC,Arrays.copyOf(data,4)))throw new IllegalArgumentException();
        return init(Cipher.DECRYPT_MODE,password,Arrays.copyOf(data,32)).doFinal(data,32,data.length-32);
    }
}
