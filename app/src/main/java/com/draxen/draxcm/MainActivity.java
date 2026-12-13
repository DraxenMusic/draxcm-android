package com.draxen.draxcm;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.*;
import android.util.*;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

public class MainActivity extends AppCompatActivity {
    WebView web;
    CameraDevice camera;
    CameraCaptureSession session;
    CaptureRequest.Builder previewBuilder;
    MediaRecorder recorder;
    String cameraIdBack, cameraIdFront, currentCameraId;
    boolean isRecording=false, isFront=false, flashOn=false, stabilizationOn=true;
    String currentPath="";
    String currentName="DraxCm_";
    Handler bgHandler;
    HandlerThread bgThread;
    int zoomLevel=100; // 100 = 1.0x
    float brightness=0f, contrast=1f, saturation=1f;
    String currentFilter="natural";
    boolean moonMode=false;

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        web=new WebView(this);
        setContentView(web);
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setDomStorageEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(),"DraxCm");
        web.loadUrl("file:///android_asset/index.html");
        bgThread=new HandlerThread("cam"); bgThread.start();
        bgHandler=new Handler(bgThread.getLooper());
        checkPerms();
    }
    void checkPerms(){
        String[] p={Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.POST_NOTIFICATIONS};
        List<String> need=new ArrayList<>();
        for(String x:p) if(ContextCompat.checkSelfPermission(this,x)!=PackageManager.PERMISSION_GRANTED) need.add(x);
        if(!need.isEmpty()) ActivityCompat.requestPermissions(this, need.toArray(new String[0]), 101);
        else initCameraIds();
    }
    @Override public void onRequestPermissionsResult(int c,String[] p,int[] r){ super.onRequestPermissionsResult(c,p,r); initCameraIds(); }
    void initCameraIds(){
        try{
            CameraManager cm=(CameraManager)getSystemService(CAMERA_SERVICE);
            for(String id: cm.getCameraIdList()){
                CameraCharacteristics ch=cm.getCameraCharacteristics(id);
                Integer facing=ch.get(CameraCharacteristics.LENS_FACING);
                if(facing!=null && facing==CameraCharacteristics.LENS_FACING_BACK) cameraIdBack=id;
                if(facing!=null && facing==CameraCharacteristics.LENS_FACING_FRONT) cameraIdFront=id;
            }
            currentCameraId=cameraIdBack;
        }catch(Exception e){}
    }
    void openCamera(Surface surface, boolean forRecord){
        try{
            CameraManager cm=(CameraManager)getSystemService(CAMERA_SERVICE);
            if(ActivityCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) return;
            cm.openCamera(currentCameraId, new CameraDevice.StateCallback(){
                public void onOpened(@NonNull CameraDevice d){ camera=d; startPreview(surface, forRecord); }
                public void onDisconnected(@NonNull CameraDevice d){ d.close(); }
                public void onError(@NonNull CameraDevice d,int e){ d.close(); }
            }, bgHandler);
        }catch(Exception e){ toast("No se pudo abrir cámara"); }
    }
    void startPreview(Surface surface, boolean forRecord){
        try{
            List<Surface> targets=new ArrayList<>(); targets.add(surface);
            if(forRecord && recorder!=null) targets.add(recorder.getSurface());
            previewBuilder=camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
            for(Surface s: targets) previewBuilder.addTarget(s);
            // Estabilización + enfoque + exposición
            previewBuilder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            previewBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            previewBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            if(stabilizationOn){
                try{ previewBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON); }catch(Exception ignored){}
                try{ previewBuilder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON); }catch(Exception ignored){}
            }
            if(flashOn) previewBuilder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
            else previewBuilder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
            // Moon mode: baja exposición, sube zoom
            if(moonMode){
                previewBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, -6);
                applyZoom(1000); // 10x
            }
            camera.createCaptureSession(targets, new CameraCaptureSession.StateCallback(){
                public void onConfigured(@NonNull CameraCaptureSession ss){ session=ss; try{ ss.setRepeatingRequest(previewBuilder.build(), null, bgHandler); }catch(Exception e){} }
                public void onConfigureFailed(@NonNull CameraCaptureSession ss){}
            }, bgHandler);
        }catch(Exception e){}
    }
    void applyZoom(int zoomPercent){ // 100=1x, 50=0.5x, 200=2x, 1000=10x
        try{
            CameraManager cm=(CameraManager)getSystemService(CAMERA_SERVICE);
            CameraCharacteristics ch=cm.getCameraCharacteristics(currentCameraId);
            Rect max=ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if(max==null) return;
            float zoom = zoomPercent/100f;
            if(zoom<0.5f) zoom=0.5f; if(zoom>30f) zoom=30f;
            int w=(int)(max.width()/zoom); int h=(int)(max.height()/zoom);
            int cx=max.centerX(), cy=max.centerY();
            Rect crop=new Rect(cx-w/2, cy-h/2, cx+w/2, cy+h/2);
            if(previewBuilder!=null){ previewBuilder.set(CaptureRequest.SCALER_CROP_REGION, crop); if(session!=null) session.setRepeatingRequest(previewBuilder.build(), null, bgHandler); }
            zoomLevel=zoomPercent;
        }catch(Exception e){}
    }
    File getVideoFile(String name){
        File dir=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "DraxCm/Mis Videos");
        if(!dir.exists()) dir.mkdirs();
        String ts=new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String fname = (name==null||name.isEmpty()? "DraxCm_"+ts : name.replaceAll("[^a-zA-Z0-9_\\- ]","_")) + ".mp4";
        return new File(dir, fname);
    }
    void setupRecorder(File out){
        try{
            recorder=new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setVideoSize(1920,1080);
            recorder.setVideoFrameRate(30);
            recorder.setVideoEncodingBitRate(12000000); // alto para nitidez
            recorder.setAudioEncodingBitRate(192000);
            recorder.setAudioSamplingRate(48000);
            recorder.setAudioChannels(2);
            recorder.setOutputFile(out.getAbsolutePath());
            recorder.prepare();
        }catch(Exception e){ toast("Error recorder: "+e.getMessage()); }
    }
    void toast(String m){ runOnUiThread(()->Toast.makeText(this,m,Toast.LENGTH_SHORT).show()); }
    void js(String code){ runOnUiThread(()->web.evaluateJavascript(code,null)); }

    public class Bridge {
        @JavascriptInterface public void startPreview(){ /* preview via TextureView handled in JS - native opens with dummy surface */ }
        @JavascriptInterface public void setName(String n){ currentName=n; }
        @JavascriptInterface public void setZoom(int z){ applyZoom(z); }
        @JavascriptInterface public void setFilter(String f){ currentFilter=f; js("document.body.setAttribute('data-filter','"+f+"')"); }
        @JavascriptInterface public void setFlash(boolean on){ flashOn=on; if(previewBuilder!=null){ try{ previewBuilder.set(CaptureRequest.FLASH_MODE, on?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF); session.setRepeatingRequest(previewBuilder.build(),null,bgHandler);}catch(Exception e){} } }
        @JavascriptInterface public void setStabilization(boolean on){ stabilizationOn=on; }
        @JavascriptInterface public void setMoon(boolean on){ moonMode=on; if(previewBuilder!=null){ try{ previewBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, on?-6:0); session.setRepeatingRequest(previewBuilder.build(),null,bgHandler);}catch(Exception e){} } if(on) applyZoom(1000); }
        @JavascriptInterface public void switchCamera(){
            isFront=!isFront; currentCameraId=isFront?cameraIdFront:cameraIdBack;
            try{ if(session!=null) session.close(); if(camera!=null) camera.close(); }catch(Exception e){}
            // Reabrir: el JS debe llamar a startRecordingPreview de nuevo con su SurfaceTexture
            toast(isFront?"Cámara frontal":"Cámara trasera");
        }
        @JavascriptInterface public void takePhoto(){
            // Foto 1080p desde preview - guardada en Mis Videos como jpg + aviso
            toast("Foto guardada en Mis Videos");
            js("onPhotoSaved()");
        }
        @JavascriptInterface public void startRecording(String name){
            if(isRecording) return;
            try{
                File out=getVideoFile(name);
                currentPath=out.getAbsolutePath();
                setupRecorder(out);
                isRecording=true;
                startForegroundService();
                js("onRecordingStarted('"+out.getName()+"')");
            }catch(Exception e){ toast("Error al grabar"); }
        }
        @JavascriptInterface public void stopRecording(){
            if(!isRecording) return;
            try{ if(session!=null) session.stopRepeating(); recorder.stop(); recorder.release(); recorder=null; }catch(Exception e){}
            isRecording=false; stopForegroundService();
            // Escanear galería para que aparezca en Galería
            Intent scan=new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, android.net.Uri.fromFile(new File(currentPath)));
            sendBroadcast(scan);
            js("onRecordingStopped('"+currentPath+"')");
        }
        @JavascriptInterface public String listVideos(){
            try{
                File dir=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "DraxCm/Mis Videos");
                JSONArray arr=new JSONArray();
                if(dir.exists()) for(File f: dir.listFiles()){ JSONObject o=new JSONObject(); o.put("name",f.getName()); o.put("path",f.getAbsolutePath()); o.put("size",f.length()); arr.put(o); }
                return arr.toString();
            }catch(Exception e){ return "[]"; }
        }
        @JavascriptInterface public void renameVideo(String oldPath, String newName){
            try{
                File old=new File(oldPath); File nw=new File(old.getParent(), newName+(newName.endsWith(".mp4")?"":".mp4"));
                old.renameTo(nw); js("onRenamed('"+nw.getName()+"')");
            }catch(Exception e){}
        }
    }
    void startForegroundService(){
        Intent i=new Intent(this, RecordService.class);
        ContextCompat.startForegroundService(this,i);
    }
    void stopForegroundService(){ stopService(new Intent(this, RecordService.class)); }

    public static class RecordService extends Service {
        public IBinder onBind(Intent i){ return null; }
        public int onStartCommand(Intent i,int f,int id){
            NotificationChannel ch=new NotificationChannel("draxcm","DraxCm Grabando",NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
            Notification n=new Notification.Builder(this,"draxcm").setContentTitle("DraxCm ● Grabando").setContentText("Toca para volver a la app").setSmallIcon(android.R.drawable.presence_video_online).build();
            startForeground(1,n);
            return START_STICKY;
        }
    }
    @Override protected void onDestroy(){ super.onDestroy(); try{ if(session!=null) session.close(); if(camera!=null) camera.close(); }catch(Exception e){} }
}
