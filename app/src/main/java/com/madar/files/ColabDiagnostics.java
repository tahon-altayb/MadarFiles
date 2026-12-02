package com.madar.files;

import android.content.Context;
import android.net.*;
import org.json.JSONObject;
import java.io.IOException;
import java.util.*;
import java.util.regex.*;

/** A bounded local report. Only fixed codes, structured ErrorInfo enums and aggregate counts are retained. */
final class ColabDiagnostics {
 private static final Object REPORT_LOCK=new Object();private static ColabDiagnostics latest;
 private final Context context;private final long started=System.nanoTime();private final List<String> lines=new ArrayList<>();private String environment="",motionEnvironment="",build="",startedAt="";
 private int musicSessions,musicWindows;private long musicFrames,musicTotalFrames;
 private final LinkedHashMap<String,String> allocations=new LinkedHashMap<>();
 private static final Set<String> FIXED=new HashSet<>(Arrays.asList("CENSOR_GPU_MEMORY","CENSOR_MODEL_NETWORK","CENSOR_JOB_PATH","CENSOR_SCHEMA","CENSOR_INPUT_LENGTH","CENSOR_INPUT_HASH","CENSOR_VIDEO_FORMAT","CENSOR_VIDEO_ORIENTATION","CENSOR_VIDEO_TIME","CENSOR_VIDEO_LENGTH","CENSOR_MODEL_OUTPUT","CENSOR_MODEL_SIZE","CENSOR_MODEL_HASH","CENSOR_OUTPUT_LENGTH","CENSOR_OUTPUT_HASH","CENSOR_GPU_REQUIRED","CENSOR_CUDNN","CENSOR_ENV","CENSOR_INSTALL","CENSOR_INSTALL_TIMEOUT","CENSOR_VIDEO_TIMEOUT","CENSOR_PREPARE","CENSOR_READY","CENSOR_UPLOAD","CENSOR_SUBMITTED","CENSOR_RESULT_VERIFIED","CENSOR_RUNTIME","MUSIC_PROFILE_LEGACY","MUSIC_PIPELINE","GPU_REUSED","MUSIC_DISK","MUSIC_SUBMITTED","MUSIC_RESULT_SCHEMA","MUSIC_PREFIX_SCHEMA","MUSIC_PACK_SCHEMA","MUSIC_CUDNN_CONV","MUSIC_CUDNN_VERSION","MUSIC_CUDNN_INSTALL","MUSIC_GPU_UNAVAILABLE","MUSIC_WIRE_LENGTH","MUSIC_WIRE_HASH","MUSIC_WIRE_ENCODING","MUSIC_GPU_WHEEL","MUSIC_GPU_PROVIDER","MUSIC_JOB_PATH","JUPYTER_PATH_INVALID","RESULT_VERIFIED","MUSIC_RESULT_SCHEMA","MUSIC_OUTPUT_HASH","MUSIC_DURATION","MUSIC_CHUNKS","MUSIC_MANIFEST","MODEL_SIZE","MODEL_HASH","UPLOAD_HASH","MODEL_CONFIG","MUSIC_OUTPUT_FORMAT","MUSIC_OUTPUT_LENGTH","MUSIC_OUTPUT_FINITE","MUSIC_TIMEOUT","MUSIC_PROCESS_EXIT","ORIGINAL_RECOVERED","RESPONSE_SCHEMA","RUNTIME_ID_MISMATCH","RUNTIME_TOKEN_INVALID","RUNTIME_TOKEN_EXPIRED","RUNTIME_EXPIRY_INVALID","RUNTIME_URL_INVALID","JUPYTER_START_TIMEOUT","LOCAL_MEMORY","LOCAL_NATIVE","START","DONE","DONE_ORIGINAL_ONLY","FAILED","CANCELLED","UNCLASSIFIED","AUDIO_DECODE","AUDIO_SEPARATION","AUDIO_SEPARATION_FALLBACK","AUDIO_READY","RUNTIME_CREATE","RUNTIME_PENDING_TIMEOUT","JUPYTER_READY","JUPYTER_CONNECT","KERNEL_CONNECT","MUSIC_PREPARE","MUSIC_READY","MUSIC_START_TIMEOUT","KERNEL_CREATE","UPLOAD_AUDIO","UPLOAD_COMPLETE","FETCH_RESULT","CLEANUP_OK","CLEANUP_PENDING","WS_OPEN","WS_RETRY","WS_CONNECT_TIMEOUT","WS_NETWORK_TIMEOUT","WS_NETWORK","WS_DNS","WS_TLS","WS_CLOSED","WS_SEND","WS_LOST_BEFORE_EXECUTION","WS_FRAME_FORMAT","WS_FRAME_SIZE","EXECUTION_QUEUED","EXECUTION_ALREADY_SENT","KERNEL_DEAD","PROCESS_TIMEOUT","REST_CONTINUES","PROGRESS_RETRY","WORKER_NOT_STARTED","WORKER_HEARTBEAT_TIMEOUT","STAGE_TIMEOUT","IO_DNS","IO_TLS","IO_TIMEOUT","IO_NETWORK","RESPONSE_TOO_LARGE","RESPONSE_INVALID_JSON","PY_FILE_NOT_FOUND","PY_MODULE_MISSING","PY_IMPORT","PY_WORKER_EXIT","PY_PERMISSION","PY_SYNTAX","PY_NAME","PY_EXECUTION"));
 static boolean stageKnown(String stage){return Arrays.asList("bootstrap","ready","gpu_dependencies","gpu_inference_check","install","gpu_check","asr_download","asr_load","asr","asr_validate","translation_check","translation_tokenizer","translation_download","translation_load","translation","translation_review","model_download","model_restore","model_save","model_load","separate","done").contains(stage);}
 static boolean safe(String code){if(code.matches("CENSOR_(KEEPER_(ACTIVE|UNCONFIRMED|RESTARTED|STOPPED|STALLED)|RESUMED_[1-3]|RUNTIME_(LISTED|NOT_LISTED|UNKNOWN)|LOST_AFTER_[0-9]{1,4}MIN)"))return true;if(code.equals("MUSIC_L4_COOLDOWN")||code.equals("RUNTIME_PENDING_DROPPED")||code.matches("MUSIC_(L4_WAIT|KEEPER_(ACTIVE|UNCONFIRMED|RESTARTED)|QUEUED|STAGE_SKIPPED|LOOKAHEAD_(USED|DROPPED|READY))"))return true;if(code.matches("MUSIC_SESSION_[1-9][0-9]?"))return true;if(code.matches("MUSIC_(BUNDLE|CUDNN_CACHE)_(DRIVE|SAVED|SESSION|UNSAVED|NO_DRIVE|SYSTEM)"))return true;if(code.matches("MUSIC_((PACK(_META)?|RESULT|PROGRESS|SERVICE)_(RETRY|MISSING)|RUNTIME_LOST|FIRST_PACK|PACK_TEXT|PROFILE_AVCASS|WINDOW_RECOVERY|AVCASS_(WEIGHTS|VIDEO|OUTPUT|DRUMS|REQUEST)|GPU_REQUIRED|CACHE_(LOCAL|DRIVE|DOWNLOAD_SAVED|DOWNLOAD_UNSAVED)|DRIVE_(LIST|AUTH))"))return true;if(code.matches("BRIEF_(ADDRESS_REQUIRED|LOGO_REQUIRED|CONTRACT_INVALID)"))return true;if(code.equals("RUNTIME_ALLOCATION_REJECTED")||code.matches("WATCH_(MUX_(RETRY|TIMEOUT)|SOURCE_(FALLBACK|LOCAL))"))return true;if(code.matches("DIRECTOR_GPU_(REQUIRED|SETUP|VERIFY|PLATFORM|BACKEND|OFFLOAD|PROBE_(TIMEOUT|RESPONSE|FAILED))|MOTION_(FETCH_(MANIFEST|VIDEO|ASSETS)|MANIFEST_TEXT_FALLBACK|BINARY_TEXT_FALLBACK|RESULT_(RETAINED|VERIFIED)|DOWNLOAD_RESUMED|TRANSFER_INVALID|OUTPUT_(FORMAT|LENGTH|HASH))"))return true;if(code.matches("AUTH_(REFRESH_START|REFRESHED|REQUIRED)"))return true;if(code.matches("MOTION_(SESSION_(REUSED|RETAINED)|KERNEL_REPAIRED)"))return true;if(code.matches("WORKER_(TIMEOUT|PROCESS|FILE|IMPORT)"))return true;if(code.matches("MOTION_ENGINE_(CUDA|CPU)"))return true;if(code.matches("MOTION_DRAFT_(GROQ|GEMINI|REJECTED|FAILED)"))return true;if(code.matches("MOTION_VOICE_(NONE|SILMA|RECORDING|GOOGLE)"))return true;if(code.matches("MOTION_STAGE_DIRECTOR_(DOWNLOAD|LOAD|CUDA|CPU|PLAN|REVIEW)"))return true;if(code.matches("SPEECH_(BACKEND|NETWORK|DEPENDENCY|TIMEOUT|DISK|MEMORY|PROCESS|INVALID|HTTP_(401|403|404|429|500|502|503|504)|SETUP_(UV|PYTHON|TORCH|PACKAGES|VALIDATE))|MOTION_CHECKPOINT_(SAVED|UNAVAILABLE|INVALID)|MOTION_STAGE_SPEECH_(INSTALL|DOWNLOAD|LOAD|PROBE|INFER)"))return true;if(code.matches("MOTION_(COMPOSE|ALIGN|RENDER|UPLOAD|START_RETRY|WORKER_FAILED|HEARTBEAT|PROCESS_EXIT|PROCESS_TIMEOUT|RESULT_MISSING|LAUNCH_FAILED|JOB_PATH|JOB_FILES|STAGE_(BOOTSTRAP|SOURCES|DIRECTOR|DESIGN|SPEECH|AUDIO|INSTALL|ALIGN|RENDER|VERIFY|DONE|FAILED))"))return true;if(FIXED.contains(code)||code.equals("WORKER_FAILED"))return true;if(!ColabSpeech.workerCode(code).equals("WORKER_FAILED"))return true;
  if(code.matches("(HTTP_|WS_HTTP_|PROGRESS_HTTP_)[1-5][0-9]{2}|WS_ATTEMPT_[12]"))return true;
  if(code.matches("GOOGLE_(SERVICE_DISABLED|SERVICE_NOT_VISIBLE|ACCESS_TOKEN_SCOPE_INSUFFICIENT|USER_PROJECT_DENIED|CONSUMER_INVALID)|DECODE_STOPPED_EARLY|RUNTIME_STEP_(RESUME|CLEANUP|SPECS|REQUEST)|UPLOAD_SOURCE|SOURCE_DECODED|SOURCE_FALLBACK|SOURCE_UNSUPPORTED|SOURCE_NO_AUDIO|SOURCE_EMPTY|SOURCE_TOO_LARGE|SOURCE_CODEC_(AAC|OPUS|VORBIS|MPEG|AC3|EAC3|FLAC|RAW|AMR|OTHER|NONE)|SOURCE_ERROR_(READ|MUXER|TRACK|START|WRITE|STOP)|UPLOAD_RETRY|MUSIC_SOURCE_(MANIFEST|HASH|UNREADABLE|DECODE|LENGTH|READ)"))return true;
  return code.startsWith("STAGE_")&&stageKnown(code.substring(6).toLowerCase(Locale.ROOT));}
 ColabDiagnostics(Context context){this(context,"");}
 ColabDiagnostics(Context context,String task){this.context=context;try{android.content.pm.PackageInfo info=context.getPackageManager().getPackageInfo(context.getPackageName(),0);build=info.versionName+" ("+info.getLongVersionCode()+")";}catch(Exception ignored){}startedAt=java.time.Instant.now().toString();synchronized(REPORT_LOCK){latest=this;}record("START");if(safe(task)&&task.matches("MOTION_(COMPOSE|ALIGN|RENDER)"))record(task);}
 synchronized void record(String code){if(!safe(code))return;if(!lines.isEmpty()&&lines.get(lines.size()-1).endsWith(" · "+code))return;
  if(lines.size()>=400)lines.remove(48);lines.add((System.nanoTime()-started)/1000000000L+"s · "+code);save();}
 synchronized void musicSession(){
  record("MUSIC_SESSION_"+(++musicSessions));
 }
 synchronized void musicWindow(long frames,long totalFrames){
  musicWindows++;musicFrames+=frames;musicTotalFrames=totalFrames;
  add("MUSIC_WINDOW_COMMITTED · "+musicWindows+" · "+musicFrames+" / "+musicTotalFrames+" frames");
 }
 synchronized void musicGpu(String gpu,int steps){
  if(gpu.matches("T4|L4|A100|OTHER")&&(steps==16||steps==24||steps==32))add("AV-CASS · "+gpu+" · "+steps+" steps");
 }
 private void add(String line){
  if(lines.size()>=400)lines.remove(48);lines.add((System.nanoTime()-started)/1000000000L+"s · "+line);save();
 }
 synchronized void measure(String phase,long millis,long bytes,long frames){
  if(!phase.matches("MUSIC_(DRIVE_(RUNTIME|CUDNN)_(LOOKUP|GET|PUT)|(RUNTIME|CUDNN)_(PACK|UNPACK)|GPU_LIB_INSTALL|WEIGHT_[1-4]|MODEL_LOAD)")&&!Arrays.asList("DECODE","WATCH_VIDEO","WATCH_PREFETCH","SOURCE","PREPARE","MODEL_CACHE","UPLOAD","PROCESS_FETCH","GPU","FETCH","MUX","CENSOR_UPLOAD","CENSOR_VIDEO","CENSOR_GPU","CENSOR_FETCH").contains(phase))return;
  if(lines.size()>=400)lines.remove(48);lines.add((System.nanoTime()-started)/1000000000L+"s · TIME_"+phase+" · "+Math.max(0,millis)+"ms · "+Math.max(0,bytes)+" bytes · "+Math.max(0,frames)+" frames");save();
 }
 void musicBundleTimings(JSONObject timings){
  if(timings==null)return;
  Iterator<String> phases=timings.keys();
  while(phases.hasNext()){
   String phase=phases.next();org.json.JSONArray row=timings.optJSONArray(phase);
   if(phase.startsWith("MUSIC_")&&row!=null&&row.length()==2)measure(phase,row.optLong(0),row.optLong(1),0);
  }
 }
 void failed(Exception error){if(error instanceof java.util.concurrent.CancellationException){record("CANCELLED");return;}issue(error);record("FAILED");}
 void issue(Exception error){boolean found=false;for(Throwable current=error;current!=null;current=current.getCause()){if(current instanceof ColabAllocation.Failure){allocation((ColabAllocation.Failure)current);found=true;}Matcher matcher=Pattern.compile("[A-Z][A-Z0-9_]+").matcher(String.valueOf(current.getMessage()));while(matcher.find()){String code=matcher.group();if(safe(code)){record(code);found=true;}}}if(!found)record("UNCLASSIFIED");}
 synchronized void allocation(ColabAllocation.Failure failure){String key=failure.gpu+":"+failure.code+":"+failure.reason;if(allocations.size()>=4&&!allocations.containsKey(key))allocations.remove(allocations.keySet().iterator().next());allocations.put(key,failure.report());record("RUNTIME_ALLOCATION_REJECTED");save();}

 synchronized void environment(JSONObject data){StringBuilder summary=new StringBuilder();for(String key:new String[]{"torch","ctranslate2","av","transformers","accelerate","bitsandbytes","huggingface-hub","cuda"}){String version=data.optString(key);if(version.matches("[0-9]{1,3}(\\.[0-9]{1,3}){1,3}"))summary.append(key).append(": ").append(version).append('\n');}String precision=data.optString("translation_precision");if(precision.equals("NF4")||precision.equals("FP16"))summary.append("Translation precision: ").append(precision).append('\n');long disk=data.optLong("disk_free_mb",-1);if(disk>=0&&disk<=10000000)summary.append("Disk free MiB: ").append(disk).append('\n');environment=summary.toString();save();}
 synchronized void motionRuntime(JSONObject data){
  StringBuilder summary=new StringBuilder();String gpu=data.optString("gpu"),variant=data.optString("variant");
  if(Arrays.asList("T4","L4","A100","OTHER").contains(gpu))summary.append("Motion GPU: ").append(gpu).append('\n');
  for(String key:new String[]{"driver","glibc"}){String value=data.optString(key);if(value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){1,3}"))summary.append(key).append(": ").append(value).append('\n');}
  if(Arrays.asList("t4_native","t4_compat","cuda").contains(variant))summary.append("Motion runtime: ").append(variant).append('\n');
  if(data.opt("model_cached") instanceof Boolean)summary.append("Model verification: ").append(data.optBoolean("model_cached")?"cached":"checked").append('\n');
  String setup=data.optString("setup_error");if(setup.matches("SETUP_[A-Z0-9_]{2,44}"))summary.append("Runtime setup: ").append(setup).append(data.optInt("setup_attempts",0)>0?" (attempt "+Math.min(9,data.optInt("setup_attempts"))+")":"").append('\n');
  Object probe=data.opt("probe_seconds");if(probe instanceof Number){double seconds=((Number)probe).doubleValue();if(Double.isFinite(seconds)&&seconds>=0&&seconds<=180)summary.append("GPU probe: ").append(String.format(Locale.ROOT,"%.3fs",seconds)).append('\n');}
  String next=summary.toString();if(!next.equals(motionEnvironment)){motionEnvironment=next;save();}
 }
 private String network(){try{ConnectivityManager manager=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);NetworkCapabilities n=manager.getNetworkCapabilities(manager.getActiveNetwork());if(n==null)return "NONE";return (n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"WIFI":n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)?"CELLULAR":"OTHER")+(n.hasTransport(NetworkCapabilities.TRANSPORT_VPN)?" + VPN":"");}catch(Exception e){return "UNKNOWN";}}
 private void save(){
  String report="مدار "+build+" · حالة آخر معالجة Colab\nوقت بدء هذه المعالجة: "+startedAt+"\nالشبكة: "+network()+"\nAndroid API: "+android.os.Build.VERSION.SDK_INT+"\n"+environment+motionEnvironment+(musicSessions>0?"جلسات الفصل: "+musicSessions+" · الدفعات المكتملة: "+musicWindows+" · "+musicFrames+" / "+musicTotalFrames+" frames\n":"")+String.join("",allocations.values())+String.join("\n",lines);
  synchronized(REPORT_LOCK){if(latest==this)context.getSharedPreferences("colab_diagnostics",0).edit().putString("report",report).apply();}}
 static String last(Context context){return context.getSharedPreferences("colab_diagnostics",0).getString("report","");}

 /** Uses local monotonic time, independent of server/device wall-clock differences. */
 static final class Watch {
  String stage="bootstrap";long stageAt,lastHeartbeatAt,lastHeartbeat=-1,lastFrames=-1;int progress=-1;
  Watch(long now){stageAt=now;lastHeartbeatAt=now;}
  void update(JSONObject state,long now)throws IOException{
   String next=state.optString("stage");if(!stageKnown(next))throw new IOException("Colab · RESPONSE_INVALID_JSON");int p=state.optInt("progress",27);
   long frames=state.optLong("completed_frames",state.optLong("bytes",-1));if(!next.equals(stage)||p>progress||frames>lastFrames){lastFrames=frames;stage=next;stageAt=now;progress=p;}
   long beat=state.optLong("heartbeat",-1);if(beat>=0&&beat!=lastHeartbeat){lastHeartbeat=beat;lastHeartbeatAt=now;}
   if(now-lastHeartbeatAt>120000)throw new IOException("Colab · WORKER_HEARTBEAT_TIMEOUT");
   long limit=(stage.equals("install")||stage.equals("gpu_dependencies"))?13*60000L:(stage.equals("translation_load")||stage.equals("translation_download"))?20*60000L:stage.equals("asr_load")?5*60000L:10*60000L;
   if(now-stageAt>limit)throw new IOException("Colab · STAGE_TIMEOUT");
  }
 }
}

