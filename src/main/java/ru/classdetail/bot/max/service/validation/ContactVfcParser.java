package ru.classdetail.bot.max.service.validation;

import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class ContactVfcParser {
    public Optional<String> extractPhone(String vfcInfo){
        if(vfcInfo == null || vfcInfo.isBlank()){
            return Optional.empty();
        }
        return vfcInfo.lines()
                .map(String::trim)
                .filter(line -> line.regionMatches(true, 0,  "TEL", 0, 3))
                .map(this::extractTelValue)
                .filter(phone -> !phone.isBlank())
                .findFirst();
    }

    private String extractTelValue(String line){
        int separatorIndex = line.indexOf(':');

        if(separatorIndex < 0 || separatorIndex == line.length() - 1){
            return "";
        }

        return line.substring(separatorIndex + 1).trim();
    }
}
