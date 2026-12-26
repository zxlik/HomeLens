package cn.homelens.gallery;

import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Vault {
    private static final String ALIAS="homelens.auto.v1";
    private static synchronized SecretKey key() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return gen.generateKey();
    }
    static String seal(String host,String secret)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(host.getBytes(UTF_8));
        return encode(cipher.getIV())+"."+encode(cipher.doFinal(Base64.decode(secret,0)));
    }
    static String proof(String host,String saved,String nonce)throws Exception{
        if(!nonce.matches("[A-F0-9]{64}"))throw new IllegalArgumentException();
        String[] parts=saved.split("\\.");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],0)));
        cipher.updateAAD(host.getBytes(UTF_8));
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(cipher.doFinal(Base64.decode(parts[1],0)),"HmacSHA256"));
        return nonce+":"+encode(mac.doFinal(nonce.getBytes(UTF_8)));
    }
    private static String encode(byte[] value){return Base64.encodeToString(value,Base64.NO_WRAP);}
}
