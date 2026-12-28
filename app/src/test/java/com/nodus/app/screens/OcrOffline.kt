package com.nodus.app
import android.content.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34], application=android.app.Application::class) abstract class OcrPath { fun go(tag:String,init:(Context)->Unit){ org.robolectric.shadows.ShadowLog.stream=System.out; val c=RuntimeEnvironment.getApplication(); init(c); val n0=Shadows.shadowOf(c).boundServiceConnections.size
    val seen=java.util.concurrent.ConcurrentLinkedQueue<String>(); Thread.setDefaultUncaughtExceptionHandler{ t,e-> seen+="THREAD ${t.name}: $e | ${e.stackTrace.take(4)}" }
    val rec=com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions.Builder().build()); var e:Any?=null
    rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(android.graphics.Bitmap.createBitmap(64,64,android.graphics.Bitmap.Config.ARGB_8888),0)).addOnCompleteListener{ e=it.exception?.let{x-> generateSequence<Throwable>(x){it.cause}.joinToString(" <- ")}?:"ok" }
    for(i in 1..60){ Thread.sleep(100); org.robolectric.shadows.ShadowLooper.idleMainLooper(); if(e!=null) break }
    println("OCRP $tag result=$e bound=${Shadows.shadowOf(c).boundServiceConnections.size-n0} seen=$seen")
    Thread.getAllStackTraces().filter{ (t,s)-> s.any{ "mlkit" in it.className } }.forEach{ (t,s)-> println("OCRP $tag stack ${t.name} "+s.take(9)) } } }
class OcrPathA:OcrPath(){ @Test fun t()=go("before"){ com.google.mlkit.common.MlKit.initialize(it) } }
class OcrPathB:OcrPath(){ @Test fun t()=go("after"){ com.nodus.app.data.OfflineMlKit.start(it) } }
