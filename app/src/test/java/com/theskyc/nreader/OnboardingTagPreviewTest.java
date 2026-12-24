package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.app.Application;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "en-rUS-w320dp")
public class OnboardingTagPreviewTest {
    @Test
    public void showsThreeOriginalAndTranslatedTagPairs() {
        LinearLayout content = inflatePreview();

        assertPreview(content.findViewById(R.id.onboarding_tag_original), "full color");
        assertPreview(content.findViewById(R.id.onboarding_tag_translation), "全彩");
        assertPreview(content.findViewById(R.id.onboarding_tag_original_glasses), "glasses");
        assertPreview(content.findViewById(R.id.onboarding_tag_translation_glasses), "眼镜");
        assertPreview(content.findViewById(R.id.onboarding_tag_original_ponytail), "ponytail");
        assertPreview(content.findViewById(R.id.onboarding_tag_translation_ponytail), "马尾");
        assertPreview(content.findViewById(R.id.onboarding_tag_example_language),
            "Example in Simplified Chinese");
    }

    @Test
    @Config(qualifiers = "ar-rSA-w320dp")
    public void displaysTheExampleLanguageAndTranslatedTagInArabic() {
        LinearLayout content = inflatePreview();

        assertPreview(content.findViewById(R.id.onboarding_tag_original), "full color");
        assertPreview(content.findViewById(R.id.onboarding_tag_translation), "بالألوان");
        assertPreview(content.findViewById(R.id.onboarding_tag_example_language), "مثال بالعربية");
    }

    private LinearLayout inflatePreview() {
        ContextThemeWrapper context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
            R.style.AppTheme_Material3);
        LinearLayout content = new LinearLayout(context);
        LayoutInflater.from(context).inflate(R.layout.content_onboarding_tags, content, true);
        return content;
    }

    private void assertPreview(TextView tag, String name) {
        assertEquals(name, tag.getText().toString());
        assertEquals(View.VISIBLE, tag.getVisibility());
        assertFalse(tag.isClickable());
    }
}
