package com.madar.files;

import android.content.Context;
import android.os.SystemClock;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** One Colab analysis loop shared by watching and by saving a covered copy. */
final class CensorAnalysis {
 interface Stage {void update(int percent,String message);}
 /** Fills the timeline for the whole video, starting at the requested position. Returns Colab's warning text. */
 static String run(Context context,PlayerInput input,String id,long durationMs,int width,int height,String target,CensorTimeline timeline,AtomicBoolean cancel,LongSupplier requested,Stage stage)throws Exception{
  // A long video outlived its Colab runtime (HTTP 404 after ~23 min). Finished scenes stay in the timeline,
  // so a fresh runtime picks up from the first missing scene instead of losing the whole job.
  for(int attempt=0;;attempt++){
   try{return session(context,input,id,durationMs,width,height,target,timeline,cancel,requested,stage,attempt);}
   catch(java.io.IOException lost){
    if(cancel.get()||attempt>=2||!MusicMailbox.recoverable(lost))throw lost;
    stage.update(-1,"انقطعت جلسة Colab؛ إعادة الاتصال ومتابعة الحجب من حيث توقف");
    long wait=android.os.SystemClock.elapsedRealtime()+5000,limit=wait+115000;
    while(android.os.SystemClock.elapsedRealtime()<wait||MusicGpuSession.busy()&&android.os.SystemClock.elapsedRealtime()<limit){ColabProbe.check(cancel);Thread.sleep(100);}
   }
  }
 }
 private static String session(Context context,PlayerInput input,String id,long durationMs,int width,int height,String target,CensorTimeline timeline,AtomicBoolean cancel,LongSupplier requested,Stage stage,int attempt)throws Exception{
  ColabMusic.Session session=null;boolean ok=false;long opened=SystemClock.elapsedRealtime();
  try{
   session=MusicGpuSession.acquireVision(context,ColabCredentials.take(),cancel,(p,m)->stage.update(-1,m));if(attempt>0)session.diagnostic.record("CENSOR_RESUMED_"+attempt);session.startWarmup();
   long next;int blocks=(int)Math.max(1,(durationMs+CensorPlan.CORE_MS-1)/CensorPlan.CORE_MS);
   while((next=CensorPlan.next(requested.getAsLong(),durationMs,timeline::has))>=0){
    ColabProbe.check(cancel);long end=Math.min(durationMs,next+CensorPlan.CORE_MS),decode=Math.max(0,next-CensorPlan.CONTEXT_MS),decodeEnd=Math.min(durationMs,end+CensorPlan.CONTEXT_MS);
    int finished=0;for(long at=0;at<durationMs;at+=CensorPlan.CORE_MS)if(timeline.has(at))finished++;
    int percent=Math.min(99,finished*100/blocks);
    stage.update(percent,"تحليل الأشخاص · "+WatchCensorService.stamp(next)+" — "+WatchCensorService.stamp(end));long began=SystemClock.elapsedRealtime();File window=null;
    try{
     window=CensorVideoWindow.extract(context,input,decode,decodeEnd,width,height,cancel);
     session.diagnostic.measure("CENSOR_VIDEO",SystemClock.elapsedRealtime()-began,window.length(),0);
     byte[] result=CensorCloudJob.run(session,window,id,decode,next,end,target,(p,m)->stage.update(percent,m));
     ColabProbe.check(cancel);timeline.install(result,next*1000,end*1000);session.healthy=true;
    }finally{if(window!=null)window.delete();}
   }
   ok=true;return session.warning;
  }catch(Exception|OutOfMemoryError|UnsatisfiedLinkError error){
   if(session!=null&&error instanceof java.io.IOException&&!cancel.get()&&MusicMailbox.recoverable((java.io.IOException)error)&&session.runtime!=null){
    // What happened to the runtime, for the next report: still assigned (our link failed) or taken back.
    session.diagnostic.record("CENSOR_LOST_AFTER_"+Math.min(9999,(SystemClock.elapsedRealtime()-opened)/60000)+"MIN");
    session.diagnostic.record("CENSOR_RUNTIME_"+session.runtime.presence());
   }
   if(session!=null&&!(error instanceof java.util.concurrent.CancellationException))session.diagnostic.failed(error instanceof Exception?(Exception)error:new java.io.IOException("LOCAL_MEMORY"));
   throw error;
  }finally{
   if(session!=null){if(!ok)session.healthy=false;session.close();}
   if(cancel.get())MusicGpuSession.awaitCancelled(cancel,(p,m)->stage.update(-1,m));
  }
 }
 private CensorAnalysis(){}
}
