package ru.classdetail.bot.max.service.validation;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.config.MaxProperties;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

@Slf4j
@Component
public class ContactHashValidator {
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private final MaxProperties maxProperties;

    public ContactHashValidator(MaxProperties maxProperties){
        this.maxProperties = maxProperties;
    }

    public boolean isValid(String vfcInfo, String receivedHash){
        String token = maxProperties.getToken();

        if(vfcInfo == null || vfcInfo.isBlank()
                || receivedHash == null || receivedHash.isBlank()
                || token == null || token.isBlank()){
            return false;
        }

        String normalizedVfc = vfcInfo.replace("\\r\\n", "\r\n");
        try{
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec key = new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);

            mac.init(key);

            byte[] calculatedHash = mac.doFinal(
                    normalizedVfc.getBytes(StandardCharsets.UTF_8)
            );
            return matchesHash(calculatedHash, receivedHash);
        } catch(Exception e){
            throw new IllegalStateException("Не удалось проверить HMAC контакта MAX", e);
        }

    }
    private boolean matchesHash(byte[] calculatedHash, String receivedHash){

        try{
            byte[] receivedBytes = HexFormat.of().parseHex(receivedHash);
            if(MessageDigest.isEqual(calculatedHash, receivedBytes)){
                return true;
            }
        }catch(IllegalArgumentException ignored){}

        try{
            byte[] receivedBytes = Base64.getDecoder().decode(receivedHash);
            if(MessageDigest.isEqual(calculatedHash, receivedBytes)){
                return true;
            };
        }catch(IllegalArgumentException ignored){}

        try{
            byte[] receivedBytes = Base64.getUrlDecoder().decode(receivedHash);
            return MessageDigest.isEqual(calculatedHash, receivedBytes);
        }catch(IllegalArgumentException ignored){
            return false;
        }
    }
}
