package com.nodus.app
import android.content.*
import android.content.pm.PackageManager
import com.google.android.datatransport.*
import com.google.android.datatransport.cct.CCTDestination
import com.google.android.datatransport.runtime.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34], application=android.app.Application::class)
class TeleTest { @Test fun t(){ val c=RuntimeEnvironment.getApplication()
  val s=c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA)
  println("TELE services "+s.services?.map{it.name}); println("TELE receivers "+s.receivers?.map{it.name}); println("TELE appmeta "+c.packageManager.getApplicationInfo(c.packageName,PackageManager.GET_META_DATA).metaData)
  TransportRuntime.initialize(c); val t=TransportRuntime.getInstance().newFactory(CCTDestination).getTransport("FIREBASE_ML_SDK",ByteArray::class.java,Encoding.of("json")){it}
  val done=java.util.concurrent.CountDownLatch(1); t.schedule(Event.ofData("x".toByteArray())){ println("TELE schedule -> "+(it?.toString()?:"queued")); done.countDown() }; println("TELE callback="+done.await(5,java.util.concurrent.TimeUnit.SECONDS))
  t.send(Event.ofData("y".toByteArray())); Thread.sleep(500)
  org.junit.Assert.assertTrue(s.services!!.none{"datatransport" in it.name}); org.junit.Assert.assertTrue(s.receivers.orEmpty().none{"datatransport" in it.name}); println("TELE perms "+c.packageManager.getPackageInfo(c.packageName,PackageManager.GET_PERMISSIONS).requestedPermissions?.toList())
  println("TELE jobs "+(c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as android.app.job.JobScheduler).allPendingJobs.size) } 
  @Test fun play(){ val c=RuntimeEnvironment.getApplication(); val sh=org.robolectric.Shadows.shadowOf(c)
    fun connect(x:Context):Int{ val n=sh.boundServiceConnections.size; var b=0
      val o=com.google.android.gms.common.internal.TelemetryLoggingOptions.builder().setApi("mlkit:vision").build()
      val k=Class.forName("com.google.android.gms.common.internal.service.zap").declaredConstructors.single(); k.isAccessible=true; println("TELE ctor "+k.parameterTypes.map{it.simpleName})
      val cs=com.google.android.gms.common.internal.ClientSettings(android.accounts.Account("a","com.google"),emptySet(),emptyMap(),0,null,c.packageName,"x",null)
      val failed=java.util.concurrent.atomic.AtomicInteger(-1)
      val cb=object:com.google.android.gms.common.api.internal.ConnectionCallbacks{ override fun onConnected(p:android.os.Bundle?){}; override fun onConnectionSuspended(p:Int){} }
      val fl=com.google.android.gms.common.api.internal.OnConnectionFailedListener{ failed.set(it.errorCode) }
      val z=k.newInstance(x,android.os.Looper.getMainLooper(),cs,o,cb,fl) as com.google.android.gms.common.internal.BaseGmsClient<*>
      z.connect(object:com.google.android.gms.common.internal.BaseGmsClient.ConnectionProgressReportCallbacks{ override fun onReportServiceBinding(r:com.google.android.gms.common.ConnectionResult){ println("TELE report "+r) } })
      org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(300); org.robolectric.shadows.ShadowLooper.idleMainLooper()
      b=sh.boundServiceConnections.size-n; println("TELE bound=$b connecting=${z.isConnecting}"); return b }
    org.junit.Assert.assertEquals("원래는 연결함",1,connect(c)); org.junit.Assert.assertEquals("막힘",0,connect(com.nodus.app.data.NoPlayServices(c)))
    com.nodus.app.data.OfflineMlKit.start(c); com.nodus.app.data.OfflineMlKit.start(c)
    val ctx=com.google.mlkit.common.sdkinternal.MlKitContext.getInstance().applicationContext; println("TELE mlkit ctx "+ctx.javaClass.simpleName); org.junit.Assert.assertTrue(ctx is com.nodus.app.data.NoPlayServices)
    val rec=com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions.Builder().build()); var e:Any?=null
    rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(android.graphics.Bitmap.createBitmap(64,64,android.graphics.Bitmap.Config.ARGB_8888),0)).addOnSuccessListener{ e="ok" }.addOnFailureListener{ e=it.toString()+" <- "+it.cause }
    for(i in 1..50){ Thread.sleep(100); org.robolectric.shadows.ShadowLooper.idleMainLooper(); if(e!=null) break }; println("TELE ocr "+e+" bound="+sh.boundServiceConnections.size) }
  @Test fun mlkitSenders(){ val c=com.nodus.app.data.NoPlayServices(RuntimeEnvironment.getApplication()); val g="com.google.android.gms.internal."
    for((cls,opt,ev) in listOf(Triple("mlkit_vision_text_common.zzuk","mlkit_vision_text_common.zztu","mlkit_vision_text_common.zztr"),Triple("mlkit_common.zzsp","mlkit_common.zzsb","mlkit_common.zzry"),Triple("mlkit_vision_common.zzmp","mlkit_vision_common.zzme","mlkit_vision_common.zzmb"))){
      val k=Class.forName(g+cls); val ctor=k.declaredConstructors.single(); ctor.isAccessible=true; println("TELE sender $cls ctor=${ctor.parameterTypes.map{it.name}} methods=${k.declaredMethods.map{it.name+it.parameterTypes.map{p->p.simpleName}}}")
      val o=ctor.parameterTypes[1]; println("TELE opt ${o.name} abstract=${java.lang.reflect.Modifier.isAbstract(o.modifiers)} statics=${o.declaredMethods.filter{java.lang.reflect.Modifier.isStatic(it.modifiers)}.map{it.name+it.parameterTypes.map{p->p.simpleName}}}")
      for(first in listOf(0,1)){ val ob=o.declaredMethods.first{java.lang.reflect.Modifier.isStatic(it.modifiers)&&it.parameterTypes.size==1}.let{ m-> m.isAccessible=true; val b=m.invoke(null,"text-recognition"); if(o.isInstance(b)) b else { b.javaClass.methods.filter{it.name=="zzb"&&it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))}.forEach{it.isAccessible=true; it.invoke(b,first)}; var cc:Class<*>?=b.javaClass; var r:Any?=null; while(cc!=null&&r==null){ cc.declaredMethods.filter{o.isAssignableFrom(it.returnType)&&it.parameterTypes.isEmpty()}.forEach{ it.isAccessible=true; r=r?:it.invoke(b) }; cc=cc.superclass }; r } }
        val z=ctor.newInstance(c,ob); var asked=0
        val send=k.declaredMethods.first{it.name=="zza"&&it.parameterTypes.size==1&&it.parameterTypes[0].isInterface}; send.isAccessible=true
        val e=java.lang.reflect.Proxy.newProxyInstance(k.classLoader,arrayOf(send.parameterTypes[0])){ _,m,_-> if(m.returnType==ByteArray::class.java){ asked++; byteArrayOf(1) } else if(m.returnType==Int::class.javaPrimitiveType) 0 else if(m.returnType==Boolean::class.javaPrimitiveType) false else null }
        send.invoke(z,e); println("TELE sender $cls prio=$first sent ok bytes=$asked") } } }
}
