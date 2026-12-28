package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
class PromptTokensTest {
  @After fun ko()=Language.use(AppLanguage.KO)
  @Test fun t(){
    fun b(m:PresetMode)=PromptBuilder.build(AppSettings(mode=m.name,researchFraming=true,strictMode=true,webSearch="AUTO"),Personalization(formatChips=FORMAT_CHIPS.map{it.id}))
    Language.use(AppLanguage.KO)
    for(m in PresetMode.entries){ val s=b(m); assertTrue("Answer in Korean unless asked otherwise." in s); assertTrue("[검증 필요: 정보 부족]" in s); assertTrue("음슴체" in s); java.io.File("$OUT/prompts/new_${m.name}.txt").writeText(s) }
    Language.use(AppLanguage.EN)
    for(m in PresetMode.entries){ val s=b(m); assertFalse(s, Regex("[가-힣]").containsMatchIn(s)); assertFalse("Answer in Korean" in s) }
  }
}
