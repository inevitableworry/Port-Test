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
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.LinkProperties;
import android.net.LinkAddress;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.text.InputType;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
 private static final int EXPORT=101, MIC=102, IMPORT=103;
 private ValueCallback<android.net.Uri[]> pendingImport;
 private PermissionRequest pendingMic;
 private String pendingCsv;
 private final ExecutorService flukeWorker=Executors.newSingleThreadExecutor();
 private boolean flukeBusy=false, destroyed=false;
 private String lastFlukeIp="";
 private String lastFlukePort="";
 private void replyFluke(JavaScriptReplyProxy reply,String code){
  if(!destroyed)try{reply.postMessage(code);}catch(RuntimeException ignored){}
 }
 private static Inet4Address localIpv4(String input) throws Exception {
  String[] parts=input.split("\\.",-1);
  if(parts.length!=4)throw new IllegalArgumentException();
  byte[] bytes=new byte[4];
  for(int i=0;i<4;i++){
   if(!parts[i].matches("0|[1-9][0-9]{0,2}"))throw new IllegalArgumentException();
   int n=Integer.parseInt(parts[i]);if(n>255)throw new IllegalArgumentException();bytes[i]=(byte)n;
  }
  Inet4Address a=(Inet4Address)InetAddress.getByAddress(bytes);
  if(!a.isSiteLocalAddress())throw new IllegalArgumentException();
  return a;
 }
 private static boolean sameSubnet(InetAddress a,LinkAddress b){
  if(!(b.getAddress() instanceof Inet4Address)||b.getAddress().equals(a))return false;
  int prefix=b.getPrefixLength();if(prefix<1||prefix>30)return false;
  byte[] x=a.getAddress(),y=b.getAddress().getAddress();
  int n=0,m=0;for(int i=0;i<4;i++){n=(n<<8)|(x[i]&255);m=(m<<8)|(y[i]&255);}
  int mask=-1<<(32-prefix),host=n&~mask;
  return (n&mask)==(m&mask)&&host!=0&&host!=~mask;
 }
 private void showFlukeDialog(JavaScriptReplyProxy reply,boolean spanish){
  if(destroyed||flukeBusy){replyFluke(reply,"busy");return;}
  flukeBusy=true;
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
  int pad=(int)(20*getResources().getDisplayMetrics().density);panel.setPadding(pad,0,pad,0);
  TextView help=new TextView(this);help.setText(spanish?"Usa solo un equipo y red autorizados. Introduce la IP de Tools > Network. Puerto TCP opcional: solo si Fluke lo ha confirmado. No se descargan resultados.":"Use only an authorized tester and network. Enter the IP from Tools > Network. Optional TCP port: only if confirmed by Fluke. No test results are downloaded.");panel.addView(help);
  EditText ip=new EditText(this);ip.setSingleLine(true);ip.setInputType(InputType.TYPE_CLASS_PHONE);ip.setHint("192.168.1.50");ip.setText(lastFlukeIp);panel.addView(ip);
  EditText port=new EditText(this);port.setSingleLine(true);port.setInputType(InputType.TYPE_CLASS_NUMBER);port.setHint(spanish?"Puerto TCP (opcional)":"TCP port (optional)");port.setText(lastFlukePort);panel.addView(port);
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle(spanish?"Prueba Wi-Fi directa":"Direct Wi-Fi test").setView(panel)
   .setNegativeButton(spanish?"Cancelar":"Cancel",(d,w)->{flukeBusy=false;replyFluke(reply,"cancelled");})
   .setPositiveButton(spanish?"Probar":"Test",null).create();
  dialog.setOnCancelListener(d->{flukeBusy=false;replyFluke(reply,"cancelled");});
  dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   try{
    Inet4Address address=localIpv4(ip.getText().toString().trim());
    String p=port.getText().toString().trim();
    int tcp=p.isEmpty()?0:Integer.parseInt(p);
    if(!p.isEmpty()&&(tcp<1||tcp>65535))throw new IllegalArgumentException();
    lastFlukeIp=address.getHostAddress();lastFlukePort=p;dialog.dismiss();replyFluke(reply,"testing");
    flukeWorker.execute(()->{String result=probeFluke(address,tcp);runOnUiThread(()->{flukeBusy=false;replyFluke(reply,result);});});
   }catch(Exception e){ip.setError(spanish?"IP privada y puerto válidos requeridos":"Enter a valid private IPv4 address and optional port");}
  }));dialog.show();
 }
 private String probeFluke(Inet4Address address,int port){
  try{
   ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
   Network selected=null;LinkProperties link=null;
   for(Network n:cm.getAllNetworks()){
    NetworkCapabilities caps=cm.getNetworkCapabilities(n);
    LinkProperties lp=cm.getLinkProperties(n);
    if(caps==null||lp==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
    for(LinkAddress la:lp.getLinkAddresses())if(sameSubnet(address,la)){selected=n;link=lp;break;}
    if(selected!=null)break;
   }
   if(selected==null||link==null)return "no_wifi_route";
   if(port!=0){
    try(Socket sock=selected.getSocketFactory().createSocket()){
     sock.connect(new InetSocketAddress(address,port),3500);return "tcp_open";
    }catch(java.net.ConnectException e){return "tcp_refused";}catch(java.net.SocketTimeoutException e){return "no_response";}
   }
   NetworkInterface nic=NetworkInterface.getByName(link.getInterfaceName());
   if(nic==null)return "no_wifi_route";
   return address.isReachable(nic,1,3500)?"reachable":"no_response";
  }catch(SecurityException e){return "permission";}catch(Exception e){return "error";}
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
    if("probe-en".equals(command)||"probe-es".equals(command))runOnUiThread(()->showFlukeDialog(reply,"probe-es".equals(command)));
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
  if(request==MIC&&pendingMic!=null){
   PermissionRequest p=pendingMic;pendingMic=null;
   if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)p.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});else p.deny();
  }
 }
 @Override protected void onDestroy(){destroyed=true;flukeWorker.shutdownNow();if(pendingMic!=null){pendingMic.deny();pendingMic=null;}if(pendingImport!=null){pendingImport.onReceiveValue(null);pendingImport=null;}super.onDestroy();}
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