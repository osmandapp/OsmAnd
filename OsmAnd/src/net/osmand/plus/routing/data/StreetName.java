package net.osmand.plus.routing.data;

import java.util.HashMap;
import java.util.Map;

public class StreetName {

    private final Map<String, String> names;
    private String voiceLanguage;

    public StreetName(Map<String, String> data) {
        this.names = data;
    }

    public StreetName() {
        names = new HashMap<>();
    }

    public String getVoiceLanguage() {
        return voiceLanguage;
    }

    public StreetName setVoiceLanguage(String voiceLanguage) {
        this.voiceLanguage = voiceLanguage;
        return this;
    }

    public Map<String, String> toMap() {
        return names;
    }
}