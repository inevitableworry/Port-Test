package com.mdf.racktracker;
import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.content.Intent;
import android.webkit.*;
import android.view.WindowInsets;
import android.widget.Toast;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import androidx.webkit.JavaScriptReplyProxy;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.Handler;
import android.os.Looper;
import android.content.pm.PackageManager;
import android.Manifest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
 private static final int EXPORT=101, MIC=102, IMPORT=103;
 private ValueCallback<android.net.Uri[]> pendingImport;
 private PermissionRequest pendingMic;
 private String pendingCsv;
 private static final int BLE_PERMISSION=104;
 private final Handler bleHandler=new Handler(Looper.getMainLooper());
 private final LinkedHashMap<String,BluetoothDevice> bleDevices=new LinkedHashMap<>();
 private BluetoothLeScanner bleScanner;
 private ScanCallback bleScan;
 private BluetoothGatt bleGatt;
 private AlertDialog bleChooser;
 private JavaScriptReplyProxy bleReply;
 private boolean bleSpanish=false,destroyed=false,blePendingPermission=false;
 private int bleGeneration=0;
 private void bleSend(String code){
  if(!destroyed&&bleReply!=null)try{bleReply.postMessage(code);}catch(RuntimeException ignored){}
 }
 private String[] blePermissions(){
  return Build.VERSION.SDK_INT>=31?new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
 }
 private boolean bleAllowed(){for(String p:blePermissions())if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)return false;return true;}
 private void bleStopScan(){
  if(bleScanner!=null&&bleScan!=null)try{bleScanner.stopScan(bleScan);}catch(Exception ignored){}
  bleScanner=null;bleScan=null;
 }
 private void bleClose(boolean notify){
  bleGeneration++;blePendingPermission=false;bleStopScan();
  if(bleChooser!=null){AlertDialog d=bleChooser;bleChooser=null;d.dismiss();}
  BluetoothGatt g=bleGatt;bleGatt=null;
  if(g!=null){try{g.disconnect();}catch(Exception ignored){}try{g.close();}catch(Exception ignored){}}
  bleDevices.clear();if(notify)bleSend("disconnected");
 }
 private void bleBegin(JavaScriptReplyProxy reply,boolean spanish){
  if(destroyed)return;
  bleClose(false);bleReply=reply;bleSpanish=spanish;
  if(!bleAllowed()){blePendingPermission=true;bleSend("permission_prompt");requestPermissions(blePermissions(),BLE_PERMISSION);return;}
  bleStartScan();
 }
 private void bleStartScan(){
  final int generation=bleGeneration;
  try{
   BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
   BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
   if(adapter==null){bleSend("unsupported");return;}
   if(!adapter.isEnabled()){bleSend("bluetooth_off");return;}
   bleScanner=adapter.getBluetoothLeScanner();
   if(bleScanner==null){bleSend("bluetooth_off");return;}
   bleDevices.clear();
   bleScan=new ScanCallback(){
    @Override public void onScanResult(int type,ScanResult result){runOnUiThread(()->{
     if(generation!=bleGeneration||bleScan!=this||result==null||result.getDevice()==null)return;
     BluetoothDevice d=result.getDevice();if(bleDevices.size()<100||bleDevices.containsKey(d.getAddress()))bleDevices.put(d.getAddress(),d);
    });}
    @Override public void onScanFailed(int error){runOnUiThread(()->{if(generation==bleGeneration&&bleScan==this){bleStopScan();bleSend("scan_failed");}});}
   };
   bleScanner.startScan(bleScan);bleSend("scanning");
   bleHandler.postDelayed(()->{if(generation==bleGeneration&&bleScan!=null){bleStopScan();blePick(generation);}},8000);
  }catch(SecurityException e){bleStopScan();bleSend("permission_denied");}catch(Exception e){bleStopScan();bleSend("scan_failed");}
 }
 private void blePick(int generation){
  if(destroyed||generation!=bleGeneration)return;
  if(bleDevices.isEmpty()){bleSend("not_found");return;}
  List<BluetoothDevice> devices=new ArrayList<>(bleDevices.values());String[] labels=new String[devices.size()];
  try{for(int i=0;i<devices.size();i++){BluetoothDevice d=devices.get(i);String n=d.getName();labels[i]=(n==null||n.isEmpty()?(bleSpanish?"Sin nombre":"Unnamed"):n)+" • "+d.getAddress();}}
  catch(SecurityException e){bleSend("permission_denied");return;}
  bleSend("choosing");
  bleChooser=new AlertDialog.Builder(this).setTitle(bleSpanish?"Selecciona tu Fluke autorizado":"Select your authorized Fluke")
   .setItems(labels,(d,w)->{bleChooser=null;if(generation==bleGeneration)bleConnect(devices.get(w),generation);})
   .setNegativeButton(bleSpanish?"Cancelar":"Cancel",(d,w)->{bleChooser=null;bleClose(true);})
   .setOnCancelListener(d->{bleChooser=null;bleClose(true);}).create();bleChooser.show();
 }
 private void bleConnect(BluetoothDevice device,int generation){
  try{
   bleSend("connecting");
   bleGatt=device.connectGatt(this,false,new BluetoothGattCallback(){
    @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){runOnUiThread(()->{
     if(generation!=bleGeneration||g!=bleGatt)return;
     if(status!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){bleClose(false);bleSend(status==BluetoothGatt.GATT_SUCCESS?"disconnected":"connect_failed");return;}
     if(state==BluetoothProfile.STATE_CONNECTED){bleSend("discovering");try{if(!g.discoverServices()){bleClose(false);bleSend("connect_failed");}}catch(Exception e){bleClose(false);bleSend("connect_failed");}}
    });}
    @Override public void onServicesDiscovered(BluetoothGatt g,int status){runOnUiThread(()->{
     if(generation!=bleGeneration||g!=bleGatt)return;
     if(status!=BluetoothGatt.GATT_SUCCESS){bleClose(false);bleSend("connect_failed");return;}
     StringBuilder info=new StringBuilder("connected");for(BluetoothGattService service:g.getServices()){if(info.length()>8000)break;info.append("|").append(service.getUuid());}
     bleSend(info.toString());
    });}
   },BluetoothDevice.TRANSPORT_LE);
   if(bleGatt==null){bleClose(false);bleSend("connect_failed");return;}
   bleHandler.postDelayed(()->{if(generation==bleGeneration&&bleGatt!=null&&bleGatt.getServices().isEmpty()){bleClose(false);bleSend("connect_failed");}},20000);
  }catch(SecurityException e){bleClose(false);bleSend("permission_denied");}catch(Exception e){bleClose(false);bleSend("connect_failed");}
 }

 @Override public void onCreate(Bundle saved) {
  super.onCreate(saved);
  if(saved!=null) pendingCsv=saved.getString("pendingCsv");
  WebView web=new WebView(this);
  WebViewAssetLoader loader=new WebViewAssetLoader.Builder()
    .addPathHandler("/assets/",new WebViewAssetLoader.AssetsPathHandler(this)).build();
  web.getSettings().setJavaScriptEnabled(true);
  web.getSettings().setDomStorageEnabled(true);
  web.getSettings().setAllowFileAccess(false);
  web.getSettings().setAllowContentAccess(true);
  web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  web.setWebViewClient(new WebViewClient(){
   @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){return loader.shouldInterceptRequest(req.getUrl());}
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}
   @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return true;}
  });
  web.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView view,ValueCallback<android.net.Uri[]> callback,FileChooserParams params){
    if(pendingImport!=null)pendingImport.onReceiveValue(null);
    pendingImport=callback;
    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType("*/*");
    i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/csv","text/plain","application/csv","application/vnd.ms-excel","application/octet-stream"});
    try{startActivityForResult(i,IMPORT);}catch(Exception e){pendingImport=null;callback.onReceiveValue(null);Toast.makeText(MainActivity.this,"No file picker available",Toast.LENGTH_LONG).show();}
    return true;
   }
   @Override public void onPermissionRequest(PermissionRequest request){
    runOnUiThread(()->{
     android.net.Uri origin=request.getOrigin();
     String[] resources=request.getResources();
     if(!"https".equals(origin.getScheme())||!"appassets.androidplatform.net".equals(origin.getHost())||(origin.getPort()!=-1&&origin.getPort()!=443)||resources.length!=1||!PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resources[0])||pendingMic!=null){request.deny();return;}
     if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED){request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});return;}
     pendingMic=request;requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},MIC);
    });
   }
   @Override public void onPermissionRequestCanceled(PermissionRequest request){runOnUiThread(()->{if(pendingMic==request)pendingMic=null;});}
  });
  if(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)){
   WebViewCompat.addWebMessageListener(web,"FlukeLocal",Collections.singleton("https://appassets.androidplatform.net"),(view,message,origin,isMainFrame,reply)->{
    if(!isMainFrame||!"https".equals(origin.getScheme())||!"appassets.androidplatform.net".equals(origin.getHost())||(origin.getPort()!=-1&&origin.getPort()!=443))return;
    String command=message.getData();
    if("scan-en".equals(command)||"scan-es".equals(command))runOnUiThread(()->bleBegin(reply,"scan-es".equals(command)));
    else if("disconnect".equals(command))runOnUiThread(()->{bleReply=reply;bleClose(true);});
   });
  }
  web.addJavascriptInterface(new Object(){
   @JavascriptInterface public void shareText(String text,String name){
    if(text==null||text.length()>1000000||name==null)return;
    runOnUiThread(()->{
     pendingCsv=text;
     Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
     i.addCategory(Intent.CATEGORY_OPENABLE);
     i.setType("text/csv");
     i.putExtra(Intent.EXTRA_TITLE,name);
     try{startActivityForResult(i,EXPORT);}catch(Exception e){pendingCsv=null;Toast.makeText(MainActivity.this,"No file picker available",Toast.LENGTH_LONG).show();}
    });
   }
  },"RackAndroid");
  setContentView(web);
  if(Build.VERSION.SDK_INT>=35){web.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);return insets;});web.requestApplyInsets();}
  web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
 }
 @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
  super.onRequestPermissionsResult(request,permissions,results);
  if(request==BLE_PERMISSION&&blePendingPermission){blePendingPermission=false;if(bleAllowed())bleStartScan();else bleSend("permission_denied");return;}
  if(request==MIC&&pendingMic!=null){
   PermissionRequest p=pendingMic;pendingMic=null;
   if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)p.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});else p.deny();
  }
 }
 @Override protected void onDestroy(){destroyed=true;bleClose(false);bleHandler.removeCallbacksAndMessages(null);if(pendingMic!=null){pendingMic.deny();pendingMic=null;}if(pendingImport!=null){pendingImport.onReceiveValue(null);pendingImport=null;}super.onDestroy();}
 @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);if(pendingCsv!=null)out.putString("pendingCsv",pendingCsv);}
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request==IMPORT){
   ValueCallback<android.net.Uri[]> cb=pendingImport;pendingImport=null;
   if(cb!=null){android.net.Uri uri=result==RESULT_OK&&data!=null?data.getData():null;cb.onReceiveValue(uri!=null&&"content".equals(uri.getScheme())?new android.net.Uri[]{uri}:null);}
   return;
  }
  if(request!=EXPORT)return;
  if(result==RESULT_OK&&data!=null&&data.getData()!=null&&pendingCsv!=null){
   try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
    if(out==null)throw new java.io.IOException("No output stream");
    out.write(pendingCsv.getBytes(StandardCharsets.UTF_8));
    Toast.makeText(this,"CSV saved",Toast.LENGTH_SHORT).show();
   }catch(Exception e){Toast.makeText(this,"CSV export failed",Toast.LENGTH_LONG).show();}
  }pendingCsv=null;
 }
}