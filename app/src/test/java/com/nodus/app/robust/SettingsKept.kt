package com.nodus.app
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import com.nodus.app.data.*
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class PersistTest {
  @Test fun a()=go("a"); @Test fun b()=go("b")
  fun go(n:String){ val app=org.robolectric.RuntimeEnvironment.getApplication(); val v=ChatViewModel(app); v.updateSettings{ it.copy(language="EN",apiKey="K$n",dailyLimit=7.0) }
    val raw=app.getSharedPreferences("nodus",0).all; println("P$n raw=$raw"); Language.use(AppLanguage.KO); val w=ChatViewModel(app); println("P$n ${w.settings.language} ${w.settings.apiKey} ${w.settings.dailyLimit} ${Language.english}"); assertTrue(Language.english); Language.use(AppLanguage.KO) }
}
