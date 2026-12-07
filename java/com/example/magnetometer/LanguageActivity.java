package com.example.magnetometer;

import android.content.Intent;
import android.os.Bundle;
import android.widget.RadioButton;
import android.widget.RadioGroup;

public class LanguageActivity extends BaseActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_language);

        RadioGroup radioGroup = findViewById(R.id.radioGroupLanguage);

        // Mevcut dili işaretle
        String currentLang = LocaleHelper.getSavedLanguage(this);
        switch (currentLang) {
            case "tr": ((RadioButton) findViewById(R.id.radioTurkish)).setChecked(true); break;
            case "de": ((RadioButton) findViewById(R.id.radioGerman)).setChecked(true);  break;
            case "ar": ((RadioButton) findViewById(R.id.radioArabic)).setChecked(true);  break;
            default:   ((RadioButton) findViewById(R.id.radioEnglish)).setChecked(true); break;
        }

        radioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            String lang;
            if      (checkedId == R.id.radioTurkish) lang = "tr";
            else if (checkedId == R.id.radioGerman)  lang = "de";
            else if (checkedId == R.id.radioArabic)  lang = "ar";
            else                                      lang = "en";

            // Dili kaydet
            LocaleHelper.setLocale(this, lang);

            // Uygulamayı tamamen yeniden başlat
            Intent intent = new Intent(this, MainMenuActivity.class);
            intent.setFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK |
                            Intent.FLAG_ACTIVITY_CLEAR_TASK |
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
            );
            startActivity(intent);
            finish();
        });
    }
}