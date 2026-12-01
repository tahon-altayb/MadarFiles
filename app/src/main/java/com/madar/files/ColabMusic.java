package com.madar.files;

import android.content.Context;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Same UVR weights, sample conversion and window policy as MusicSeparator. */
final class ColabMusic {
 static final int RATE=44100,CORE=4*RATE;
 static final String MODEL_SHA="e411182ce2c53541fefdcc99a8f46f2fe03978eb22038b9497c1d9d95a00fad4";
 static final class Result {File pcm;String warning="";}
 static String sha(byte[] data)throws Exception {byte[] hash=MessageDigest.getInstance("SHA-256").digest(data);StringBuilder s=new StringBuilder();for(byte b:hash)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
 static String asset(Context c,String name)throws IOException {try(InputStream in=c.getAssets().open("colab/"+name);ByteArrayOutputStream out=new ByteArrayOutputStream()){FilesUtil.copy(in,out);return out.toString("UTF-8");}}
 /** Download through the same bounded, authenticated Contents client used by production. */
 static void fetchResult(ColabRuntime runtime,String folder,long total,int count,File output,AtomicBoolean cancel,MusicSeparator.Progress progress)throws Exception{
  boolean complete=false;
  try{
   JSONObject manifest=ColabRuntime.parseJson(runtime.getText(folder+"/result.json",65536));JSONArray chunks=manifest.optJSONArray("chunks");
   if(total<=0||total>600L*RATE||count!=(total+CORE-1)/CORE||chunks==null||manifest.optLong("frames",-1)!=total||manifest.optInt("sample_rate")!=RATE||manifest.optInt("channels")!=2||!MODEL_SHA.equals(manifest.optString("model_sha256"))||chunks.length()!=count)throw new IOException("Colab · MUSIC_RESULT_SCHEMA");
   try(OutputStream out=new BufferedOutputStream(new FileOutputStream(output))){
    JSONArray packs=manifest.optJSONArray("packs");
    if(packs!=null){if(packs.length()!=(total+4L*CORE-1)/(4L*CORE))throw new IOException("Colab · MUSIC_PACK_SCHEMA");for(int i=0;i<packs.length();i++){ColabProbe.check(cancel);out.write(fetchPack(runtime,folder,chunks,packs.getJSONObject(i),i,total));progress.update(97,"استرجاع الصوت المفصول دون فقد · "+(i+1)+" / "+packs.length());}}
    else {
    for(int i=0;i<count;i++){
     ColabProbe.check(cancel);JSONObject part=chunks.optJSONObject(i);long expected=Math.min(CORE,total-(long)i*CORE)*4;
     if(part==null||part.optLong("bytes",-1)!=expected||!part.optString("sha256").matches("[a-f0-9]{64}"))throw new IOException("Colab · MUSIC_RESULT_SCHEMA");
     byte[] data=runtime.getBinary(folder+"/output_"+i+".pcm",2*1024*1024);
     if(data.length!=expected)throw new IOException("Colab · MUSIC_OUTPUT_LENGTH");
     if(!sha(data).equals(part.getString("sha256")))throw new IOException("Colab · MUSIC_OUTPUT_HASH");
     out.write(data);progress.update(97,"استرجاع الصوت المفصول · "+(i+1)+" / "+count);
    }
    }
   }
   if(output.length()!=total*4)throw new IOException("Colab · MUSIC_OUTPUT_LENGTH");
   complete=true;
  }finally{if(!complete)output.delete();}
 }
 static byte[] fetchPack(ColabRuntime runtime,String folder,JSONArray chunks,JSONObject pack,int index,long total)throws Exception{
  int expected=(int)(Math.min(4L*CORE,total-4L*CORE*index)*4);int count=(int)((total+CORE-1)/CORE),end=Math.min(count,(index+1)*4);
  if(expected<=0||pack.optLong("bytes",-1)!=expected||!pack.optString("sha256").matches("[a-f0-9]{64}")||end>chunks.length())throw new IOException("Colab · MUSIC_PACK_SCHEMA");
  byte[] bytes=MusicWire.fetch(runtime,folder+"/pack_"+index+".pcm",pack,expected);
  for(int k=index*4;k<end;k++){int from=(k-index*4)*CORE*4,to=Math.min(bytes.length,from+CORE*4);JSONObject part=chunks.getJSONObject(k);if(part.optLong("bytes")!=to-from||!sha(java.util.Arrays.copyOfRange(bytes,from,to)).equals(part.optString("sha256")))throw new IOException("Colab · MUSIC_OUTPUT_HASH");}return bytes;
 }
 static Result run(Context c,AudioPipeline.Decoded audio,ColabCredentials.Grant grant,AtomicBoolean cancel,MusicSeparator.Progress progress)throws Exception {return run(c,audio,grant,cancel,progress,null);}
 static Result run(Context c,AudioPipeline.Decoded audio,ColabCredentials.Grant grant,AtomicBoolean cancel,MusicSeparator.Progress progress,LiveSeparation.Session live)throws Exception {
  try(Session session=MusicGpuSession.acquire(c,grant,cancel,progress)){Result result=session.run(audio,progress,live);result.warning=session.warning;return result;}
 }
 /** One owned runtime, kernel and GPU model for all windows in this viewing session. */
 static final class Session implements AutoCloseable {
  final Context context;final AtomicBoolean cancel=new AtomicBoolean();volatile AtomicBoolean callerCancel;volatile MusicSeparator.Progress status;final long createdAt=android.os.SystemClock.elapsedRealtime();volatile boolean healthy;boolean leased=true;private Thread cancelWatcher;private long cancelGeneration;final ColabRuntime runtime;ColabDiagnostics diagnostic;
  final String root="madar_"+UUID.randomUUID().toString().replace("-","");String pipeline=MusicPipeline.LEGACY;String kernel;ColabKernel.Session channel;volatile boolean initialized,closed;boolean liveAvcass;String gpuTier="";int avSteps,batch;long lastColdStartMs,lastUploadMs,lastProcessMs;final java.util.concurrent.CountDownLatch storageReady=new java.util.concurrent.CountDownLatch(1);volatile String warning="";private String modelStorageToken;private java.util.concurrent.FutureTask<Void> initializer;
  boolean visionOnly,visionReady,musicReady=true;String visionRoot;int visionBatch;
  Session(Context c,ColabCredentials.Grant grant,AtomicBoolean cancel,MusicSeparator.Progress progress)throws IOException{this(c,grant,cancel,progress,null);}
  Session(Context c,ColabCredentials.Grant grant,AtomicBoolean cancel,MusicSeparator.Progress progress,ColabDiagnostics operation)throws IOException{if(grant==null)throw new IOException("أعد الاتصال بحساب Colab للفصل السحابي");context=c.getApplicationContext();status=progress;modelStorageToken=grant.takeModelStorage();runtime=new ColabRuntime(context,grant,this.cancel);bind(cancel,progress,operation);}
  synchronized void bind(AtomicBoolean caller,MusicSeparator.Progress progress,ColabDiagnostics operation){final long ticket=++cancelGeneration;diagnostic=operation==null?new ColabDiagnostics(context):operation;if(operation!=null)diagnostic.musicSession();if(initialized){diagnostic.record("GPU_REUSED");diagnostic.musicGpu(gpuTier,avSteps);}callerCancel=caller;status=progress;cancel.set(false);leased=true;healthy=false;cancelWatcher=new Thread(()->{try{while(!Thread.currentThread().isInterrupted()){if(caller.get()){synchronized(Session.this){if(ticket==cancelGeneration)cancel.set(true);}return;}Thread.sleep(50);}}catch(InterruptedException ignored){}},"madar-gpu-job-cancel");cancelWatcher.setDaemon(true);cancelWatcher.start();}
  synchronized void bind(AtomicBoolean caller,MusicSeparator.Progress progress,String profile,ColabDiagnostics operation){pipeline=MusicPipeline.checked(profile);bind(caller,progress,operation);}
  synchronized void stopWatcher(){cancelGeneration++;if(cancelWatcher!=null)cancelWatcher.interrupt();}
  synchronized void startWarmup(){if(initializer!=null)return;initializer=new java.util.concurrent.FutureTask<>(()->{initialize();return null;});Thread thread=new Thread(initializer,"madar-colab-warmup");thread.setDaemon(true);thread.start();}
  void awaitReady()throws Exception{startWarmup();for(;;){ColabProbe.check(cancel);try{initializer.get(200,java.util.concurrent.TimeUnit.MILLISECONDS);return;}catch(java.util.concurrent.TimeoutException waiting){}catch(java.util.concurrent.ExecutionException error){Throwable cause=error.getCause();if(cause instanceof Exception)throw (Exception)cause;if(cause instanceof Error)throw (Error)cause;throw new IOException("تعذر بدء جلسة Colab");}}}
  private void initialize()throws Exception{
   try{initializeEngine();}catch(Exception error){diagnostic.failed(error);throw error;}finally{storageReady.countDown();}
  }
  private void initializeEngine()throws Exception{
   if(initialized)return;runtime.allocationEvents=diagnostic::allocation;runtime.authEvents=code->diagnostic.record(code);runtime.transferEvents=code->diagnostic.record(code);diagnostic.record(MusicPipeline.AVCASS.equals(pipeline)?"MUSIC_PROFILE_AVCASS":"MUSIC_PROFILE_LEGACY");diagnostic.record("RUNTIME_CREATE");runtime.avcassGpuRouting=MusicPipeline.AVCASS.equals(pipeline);runtime.create((p,m)->status.update(p,m),true);
   long ready=System.nanoTime()+java.util.concurrent.TimeUnit.MINUTES.toNanos(3);
   status.update(13,"GPU مخصص · انتظار استجابة محرك التنفيذ");diagnostic.record("JUPYTER_CONNECT");
   while(true){ColabProbe.check(cancel);try{runtime.jupyter("GET","api/kernelspecs",null,1024*1024);break;}catch(IOException e){if(!(e instanceof ColabRuntime.NetworkFailure)&&(!(e instanceof ColabRuntime.HttpFailure)||(((ColabRuntime.HttpFailure)e).status<500&&((ColabRuntime.HttpFailure)e).status!=404&&((ColabRuntime.HttpFailure)e).status!=429)))throw e;if(System.nanoTime()>ready)throw new IOException("Colab · JUPYTER_START_TIMEOUT");Thread.sleep(1000);}}
   status.update(14,"تجهيز ملفات محرك الفصل على جلسة GPU");
   runtime.jupyter("PUT","api/contents/"+root,new JSONObject().put("type","directory"),1024*1024);runtime.put(root+"/music_worker.py",asset(context,"music_worker.py"),"text");runtime.put(root+"/music_launch.py",asset(context,"music_launch.py"),"text");
   for(String script:new String[]{"drive_model_cache.py","music_drive_bundle.py"})runtime.put(root+"/"+script,asset(context,script),"text");
   if(MusicPipeline.AVCASS.equals(pipeline)){
    for(String script:new String[]{"music_avcass.py","music_avcass_setup.py"})runtime.put(root+"/"+script,asset(context,script),"text");
   }
   runtime.put(root+"/engine.json",new JSONObject().put("pipeline",pipeline).put("drive_input",true).put("route_by_gpu",runtime.avcassGpuRouting).toString(),"text");
   diagnostic.record("JUPYTER_READY");status.update(15,"بدء نواة Python للفصل");diagnostic.record("KERNEL_CREATE");
   String id=runtime.jupyter("POST","api/kernels",new JSONObject().put("name","python3").put("path",root),1024*1024).getString("id");if(!id.matches("[a-zA-Z0-9-]{1,100}"))throw new IOException("معرف نواة Colab غير صالح");kernel=id;
   status.update(16,"الاتصال بنواة Python على GPU");diagnostic.record("KERNEL_CONNECT");channel=runtime.openKernel(kernel,diagnostic::record);
   storageReady.countDown();
   if(visionOnly){initialized=true;musicReady=false;channel.close();channel=null;diagnostic.record("CENSOR_RUNTIME");return;}
   status.update(27,"بدء محرك فصل الموسيقى على GPU");diagnostic.record("MUSIC_PREPARE");
   MusicStartup startup=new MusicStartup(runtime,root,cancel,(p,m)->status.update(p,m),diagnostic);
   String warmup=musicWarmup();
   channel.execute(warmup,startup::poll);
   startup.awaitReady();
   liveAvcass=startup.liveAvcass();gpuTier=startup.gpuTier();avSteps=startup.avSteps();
   if(startup.cacheMissing())warning="لم تكتمل نسخة تجهيز الفصل في Drive؛ راجع إذن التخزين ومساحته.";
   initialized=true;channel.close();channel=null;
   keeperCheckedAt=android.os.SystemClock.elapsedRealtime();
   Thread keeper=new Thread(()->startKeeper(false),"madar-colab-keeper");keeper.setDaemon(true);keeper.start();
  }
  private String keeperKernel;private volatile long keeperCheckedAt;private final Object keeperLock=new Object();
  /**
   * The worker runs as a subprocess that Android reaches through files, so to Colab the runtime looked idle
   * and could be reclaimed mid-separation. A second kernel runs one cell that keeps executing while batches
   * arrive (it ends by itself after ten quiet minutes). Never fatal: separation goes on without it.
   */
  private void startKeeper(boolean restart){
   synchronized(keeperLock){
   if(closed)return;
   try{
    ColabProbe.check(cancel);
    if(keeperKernel==null){
     String id=runtime.jupyter("POST","api/kernels",new JSONObject().put("name","python3").put("path",root),1024*1024).getString("id");
     if(!id.matches("[a-zA-Z0-9-]{1,100}"))throw new IOException("Colab · KEEPER_KERNEL");
     keeperKernel=id;
    }
    try(ColabKernel.Session keeper=runtime.openKernel(keeperKernel,code->{})){
     keeper.submit("SERVICE_FOLDER = "+JSONObject.quote(root)+"\n"+asset(context,"music_keeper.py"));
     long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
     while(System.nanoTime()<until){
      ColabProbe.check(cancel);
      if(keeper.finished()!=null)break;
      if("running".equals(keeperState())&&keeperBeat>=0){keeperCheckedAt=android.os.SystemClock.elapsedRealtime();diagnostic.record(restart?"MUSIC_KEEPER_RESTARTED":"MUSIC_KEEPER_ACTIVE");return;}
      Thread.sleep(1000);
     }
    }
    diagnostic.record("MUSIC_KEEPER_UNCONFIRMED");
   }catch(java.util.concurrent.CancellationException stopped){return;}
   catch(InterruptedException stopped){Thread.currentThread().interrupt();return;}
   catch(Exception unavailable){diagnostic.record("MUSIC_KEEPER_UNCONFIRMED");}
   keeperCheckedAt=android.os.SystemClock.elapsedRealtime();
   }
  }
  private long keeperBeat=-1;
  // «حجب الأشخاص» ran with no keeper at all: Colab saw an idle runtime and took it back after ~20 minutes
  // (MUSIC_RUNTIME_LOST · HTTP_404 in the middle of a long video). Its worker folder gets its own keeper.
  private String visionKeeperKernel;private volatile long visionKeeperCheckedAt;private long visionKeeperBeat=-1;
  private final java.util.concurrent.atomic.AtomicBoolean visionKeeperBusy=new java.util.concurrent.atomic.AtomicBoolean();
  /** Never delays a batch: the check runs beside it. */
  void keepVisionAliveSoon(){
   if(closed||!visionReady||!visionKeeperBusy.compareAndSet(false,true))return;
   Thread worker=new Thread(()->{try{keepVisionAlive();}catch(RuntimeException ignored){}finally{visionKeeperBusy.set(false);}},"madar-censor-keeper");worker.setDaemon(true);worker.start();
  }
  void keepVisionAlive(){
   if(closed||!visionReady||visionRoot==null)return;
   long now=android.os.SystemClock.elapsedRealtime();
   synchronized(keeperLock){
    if(visionKeeperKernel!=null&&now-visionKeeperCheckedAt<120000)return;
    visionKeeperCheckedAt=now;
    if(visionKeeperKernel!=null&&"running".equals(visionKeeperState()))return;
    boolean restart=visionKeeperKernel!=null;
    try{
     ColabProbe.check(cancel);
     if(visionKeeperKernel==null){
      String id=runtime.jupyter("POST","api/kernels",new JSONObject().put("name","python3").put("path",visionRoot),1024*1024).getString("id");
      if(!id.matches("[a-zA-Z0-9-]{1,100}"))throw new IOException("Colab · KEEPER_KERNEL");
      visionKeeperKernel=id;
     }
     try(ColabKernel.Session keeper=runtime.openKernel(visionKeeperKernel,code->{})){
      keeper.submit("SERVICE_FOLDER = "+JSONObject.quote(visionRoot)+"\n"+asset(context,"music_keeper.py"));
      long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
      while(System.nanoTime()<until){
       ColabProbe.check(cancel);
       if(keeper.finished()!=null)break;
       if("running".equals(visionKeeperState())&&visionKeeperBeat>=0){diagnostic.record(restart?"CENSOR_KEEPER_RESTARTED":"CENSOR_KEEPER_ACTIVE");visionKeeperCheckedAt=android.os.SystemClock.elapsedRealtime();return;}
       Thread.sleep(1000);
      }
     }
     diagnostic.record("CENSOR_KEEPER_UNCONFIRMED");
    }catch(java.util.concurrent.CancellationException stopped){throw stopped;}
    catch(InterruptedException stopped){Thread.currentThread().interrupt();}
    catch(Exception unavailable){diagnostic.record("CENSOR_KEEPER_UNCONFIRMED");}
   }
  }
  private String visionKeeperState(){
   try{
    JSONObject state=new JSONObject(runtime.getText(visionRoot+"/keeper.json",4096,10000));
    long beat=state.optLong("beat",-1),previous=visionKeeperBeat;visionKeeperBeat=beat;
    String value=state.optString("state");
    return "running".equals(value)&&beat==previous&&previous>=0?"stalled":value;
   }catch(Exception missing){return "";}
  }
  /** "running" only while the cell is alive: its beat must have moved since the previous look. */
  private String keeperState(){
   try{
    JSONObject state=new JSONObject(runtime.getText(root+"/keeper.json",4096,10000));
    long beat=state.optLong("beat",-1),previous=keeperBeat;keeperBeat=beat;
    String value=state.optString("state");
    return "running".equals(value)&&beat==previous&&previous>=0?"stalled":value;
   }catch(Exception missing){return "";}
  }
  /** Before a batch: restart the keeper if it ended (quiet pause, or a reused session). Checked at most every two minutes. */
  private void ensureKeeper(){
   if(!initialized||closed||visionOnly&&!musicReady)return;
   if(android.os.SystemClock.elapsedRealtime()-keeperCheckedAt<120000)return;
   keeperCheckedAt=android.os.SystemClock.elapsedRealtime();
   if(!"running".equals(keeperState()))startKeeper(true);
  }

  void awaitStorage()throws Exception{
   startWarmup();while(!storageReady.await(100,java.util.concurrent.TimeUnit.MILLISECONDS))ColabProbe.check(cancel);
   ColabProbe.check(cancel);if(initializer.isDone())awaitReady();
  }
  void checkInitialization()throws Exception{if(initializer!=null&&initializer.isDone())awaitReady();}
  /** True once the session's start has failed (Google refused the account, no GPU): nothing sent to it can succeed. */
  synchronized boolean warmupFailed(){
   java.util.concurrent.FutureTask<Void> task=initializer;if(task==null||!task.isDone())return false;
   try{task.get();return false;}catch(InterruptedException stop){Thread.currentThread().interrupt();return false;}catch(java.util.concurrent.ExecutionException|java.util.concurrent.CancellationException failed){return true;}
  }
  /** The job from the clip's own compressed audio. A SourceRejected leaves the session healthy for the decoded upload. */
  Result runSource(AudioPipeline.Compressed audio,long endUs,MusicSeparator.Progress progress,LiveSeparation.Session live)throws Exception{
   healthy=false;try{if(initialized&&!musicReady)prepareMusicAfterVision();Result result=MusicCloudJob.runSource(this,audio,endUs,progress,live);healthy=true;return result;}
   catch(MusicCloudJob.SourceRejected rejected){healthy=true;throw rejected;}
   catch(Exception error){diagnostic.failed(error);throw error;}
  }
  Result run(AudioPipeline.Decoded audio,MusicSeparator.Progress progress,LiveSeparation.Session live)throws Exception{
   return run(audio,null,progress,live,null);
  }
  Result run(AudioPipeline.Decoded audio,File video,MusicSeparator.Progress progress,LiveSeparation.Session live,java.util.function.Consumer<Boolean> watchMode)throws Exception{
   healthy=false;try{if(initialized&&!musicReady)prepareMusicAfterVision();ensureKeeper();Result result=MusicCloudJob.run(this,audio,video,progress,live,watchMode);healthy=true;return result;}
   catch(Exception error){diagnostic.failed(error);throw error;}
  }
  /** Upload the next watch window while the current one separates (no state change if it fails: the caller runs it normally). */
  MusicCloudJob.Staged stage(AudioPipeline.Decoded audio,File video,MusicSeparator.Progress progress)throws Exception{
   if(closed||!initialized||!musicReady)throw new IOException("Colab · MUSIC_NOT_READY");
   return MusicCloudJob.stage(this,audio,video,progress);
  }
  Result collect(MusicCloudJob.Staged staged,MusicSeparator.Progress progress,LiveSeparation.Session live,java.util.function.Consumer<Boolean> watchMode)throws Exception{
   if(staged.session!=this)throw new IOException("Colab · MUSIC_JOB_PATH");
   healthy=false;try{ensureKeeper();Result result=MusicCloudJob.collect(staged,progress,live,watchMode);healthy=true;return result;}
   catch(Exception error){diagnostic.failed(error);throw error;}
  }
  String visionStoragePrefix(){return "MADAR_MODEL_STORAGE_GRANT = "+JSONObject.quote(modelStorageToken)+"\n";}
  private static synchronized String bundleKey(Context context)throws IOException{
   android.content.SharedPreferences prefs=context.getSharedPreferences("colab_music_bundle_cache",0);
   String saved=prefs.getString("key","");
   if(saved.matches("[a-f0-9]{64}"))return saved;
   byte[] random=new byte[32];new java.security.SecureRandom().nextBytes(random);
   StringBuilder key=new StringBuilder(64);for(byte value:random)key.append(String.format(Locale.ROOT,"%02x",value&255));
   if(!prefs.edit().putString("key",key.toString()).commit())throw new IOException("تعذر حفظ مفتاح حزم الفصل على الجهاز");
   return key.toString();
  }
  private String musicWarmup()throws Exception{
   String grant=modelStorageToken;modelStorageToken=null;
   if(grant!=null&&!grant.isEmpty()){
    grant=new JSONObject().put("drive",grant).put("key",bundleKey(context)).toString();
   }
   return
    "MADAR_MODEL_STORAGE_GRANT = "+JSONObject.quote(grant)+"\nSERVICE_FOLDER = "+JSONObject.quote(root)+"\n"+asset(context,"music_warmup.py");
  }
  private void prepareMusicAfterVision()throws Exception{
   runtime.put(root+"/progress.json",new JSONObject().put("stage","bootstrap").put("progress",27).put("heartbeat",0).toString(),"text");
   channel=runtime.openKernel(kernel,diagnostic::record);MusicStartup startup=new MusicStartup(runtime,root,cancel,(p,m)->status.update(p,m),diagnostic);
   try{channel.execute(musicWarmup(),startup::poll);startup.awaitReady();musicReady=true;}
   finally{channel.close();channel=null;}
  }
  @Override public void close(){MusicGpuSession.release(this);}
  void dispose(){synchronized(this){if(closed)return;closed=true;modelStorageToken=null;}cancel.set(true);stopWatcher();if(channel!=null)channel.close();status.update(98,"إغلاق جلسة المعالجة السحابية…");boolean interrupted=false;if(initializer!=null)for(;;)try{initializer.get();break;}catch(InterruptedException stop){interrupted=true;}catch(java.util.concurrent.ExecutionException failure){break;}if(visionRoot!=null)runtime.stopMusicWorker(visionRoot);runtime.stopMusicWorker(root);boolean cleaned=runtime.cleanup();diagnostic.record(cleaned?"CLEANUP_OK":"CLEANUP_PENDING");if(!cleaned)warning=(warning.isEmpty()?"":warning+" ")+ "تعذر تأكيد إيقاف جلسة Colab؛ افتح اتصال Colab لإيقاف جلسة مدار السابقة.";runtime.close();if(interrupted)Thread.currentThread().interrupt();}
 }
}
