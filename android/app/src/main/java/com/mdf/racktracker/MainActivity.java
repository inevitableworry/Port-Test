package com.mdf.racktracker;
import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.content.Intent;
import android.webkit.*;
import android.view.WindowInsets;
import android.widget.Toast;
import androidx.webkit.WebViewAssetLoader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
 private static final int EXPORT=101;
 private String pendingCsv;
 @Override public void onCreate(Bundle saved) {
  super.onCreate(saved);
  if(saved!=null) pendingCsv=saved.getString("pendingCsv");
  WebView web=new WebView(this);
  WebViewAssetLoader loader=new WebViewAssetLoader.Builder()
    .addPathHandler("/assets/",new WebViewAssetLoader.AssetsPathHandler(this)).build();
  web.getSettings().setJavaScriptEnabled(true);
  web.getSettings().setDomStorageEnabled(true);
  web.getSettings().setAllowFileAccess(false);
  web.getSettings().setAllowContentAccess(false);
  web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  web.setWebViewClient(new WebViewClient(){
   @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){return loader.shouldInterceptRequest(req.getUrl());}
   @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}
   @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return true;}
  });
  web.setWebChromeClient(new WebChromeClient());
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
 @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);if(pendingCsv!=null)out.putString("pendingCsv",pendingCsv);}
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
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