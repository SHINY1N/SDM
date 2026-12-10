package dev.shiny.datamanager;
import android.app.*; import android.content.*; import android.os.*; import android.webkit.*; import android.net.Uri; import android.view.*;
public class Monitor extends Service {
 public static final String HOME="https://www.alditalk-kundenportal.de/portal/auth/uebersicht/";
 public static Monitor instance; public WebView web; public boolean running=false, loading=false; public String status="Pausiert – bitte anmelden"; public long last=0;
 private boolean inspectAfterLoad=false; private int generation=0;
 private final Handler h=new Handler(Looper.getMainLooper()); private PowerManager.WakeLock lock;
 private final Runnable tick=new Runnable(){public void run(){if(!running)return; refresh(); h.postDelayed(this,50000);}};
 @Override public void onCreate(){super.onCreate();instance=this;
 NotificationManager nm=getSystemService(NotificationManager.class); nm.createNotificationChannel(new NotificationChannel("monitor","Datenmonitor",NotificationManager.IMPORTANCE_LOW));
 web=new WebView(this); web.getSettings().setJavaScriptEnabled(true); web.getSettings().setDomStorageEnabled(true); web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false); web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW); CookieManager.getInstance().setAcceptCookie(true);
 web.setWebViewClient(new WebViewClient(){@Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap b){loading=true;} @Override public void onPageFinished(WebView v,String url){loading=false;CookieManager.getInstance().flush();if(inspectAfterLoad && running){inspectAfterLoad=false;int token=generation;h.postDelayed(()->inspect(token,0),2000);}}}); web.loadUrl(HOME);
 }
 @Override public int onStartCommand(Intent i,int flags,int id){ if(i!=null&&"pause".equals(i.getAction())){pause();return START_NOT_STICKY;} startForeground(1,notification());return START_NOT_STICKY; }
 private Notification notification(){PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT); PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Monitor.class).setAction("pause"),PendingIntent.FLAG_IMMUTABLE);return new Notification.Builder(this,"monitor").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Shiny Data Manager").setContentText(status).setContentIntent(open).setOngoing(running).addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"Pause",stop).build()).build();}
 void update(String s){status=s;getSystemService(NotificationManager.class).notify(1,notification());}
 public void start(){if(running)return;running=true; lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"shiny:monitor");lock.acquire();update("Aktiv – Refresh alle 50 Sekunden");h.postDelayed(tick,50000);}
 public void pause(){running=false;generation++;inspectAfterLoad=false;h.removeCallbacks(tick);if(lock!=null&&lock.isHeld())lock.release();update("Pausiert");}
 public void refresh(){if(loading)return;String url=web.getUrl(); if(url==null)return;Uri u=Uri.parse(url);String host=u.getHost(); if(!"https".equals(u.getScheme())||host==null||!(host.equals("alditalk-kundenportal.de")||host.equals("www.alditalk-kundenportal.de"))){pause();update("Login oder externe Seite – pausiert");return;}
 web.evaluateJavascript("(function(){return !!document.querySelector('input[type=password],input[autocomplete=one-time-code],input[type=tel],input[autocomplete=username]') || /login|anmelden|verification|otp|2fa/i.test(location.pathname) || (document.activeElement && /INPUT|TEXTAREA/.test(document.activeElement.tagName));})()", result->{if(!"false".equals(result)){pause();update("Eingabe erkannt – bitte anmelden und erneut starten");return;}last=System.currentTimeMillis();inspectAfterLoad=running;generation++;web.reload();update(running?"Aktiv – zuletzt aktualisiert "+new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.GERMANY).format(new java.util.Date(last)):"Manuell aktualisiert");}); }
 private void inspect(int token,int attempt){
 if(!running||token!=generation||loading)return;
 String script="(function(){"+
 "if(location.protocol!=='https:'||!['www.alditalk-kundenportal.de','alditalk-kundenportal.de'].includes(location.hostname)||!location.pathname.startsWith('/portal/auth/uebersicht'))return 'auth';"+
 "const visible=e=>e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden';"+
 "if([...document.querySelectorAll('input:not([type=hidden])')].some(e=>visible(e)&&(/password|tel|one-time-code/i.test(e.type+' '+e.autocomplete)||/code|otp|tan/i.test(e.name+' '+e.id))))return 'auth';"+
 "if(document.body.innerText.includes('Bestellung erhalten'))return 'success';"+
 "if(!document.body.innerText.includes('Tarif M')||!document.body.innerText.includes('Inland'))return 'wait';"+
 "const items=[...document.querySelectorAll('button,[role=button],a')].filter(e=>visible(e)&&(e.innerText||e.getAttribute('aria-label')||'').trim().replace(/\\s+/g,'')==='+1GB');"+
 "if(items.length!==1)return 'wait';const e=items[0];"+
 "if(e.disabled||e.matches(':disabled')||e.closest('[aria-disabled=true],[disabled],[inert]')||getComputedStyle(e).pointerEvents==='none')return 'disabled';"+
 "const colors=[e,...e.querySelectorAll('*')].map(n=>getComputedStyle(n).backgroundColor);"+
 "const blue=colors.some(c=>{let m=c.match(/rgba?\\(([^)]+)\\)/);if(!m)return false;let [r,g,b,a]=m[1].split(',').map(Number);return (a===undefined||a>0.8)&&b>r+20&&b>g+15&&r<100&&g<130;});"+
 "if(!blue)return 'disabled';e.click();return 'clicked';})()";
 web.evaluateJavascript(script,result->{if(!running||token!=generation)return;
 if("\"auth\"".equals(result)){pause();update("Login / 2FA – bitte anmelden und erneut starten");}
 else if("\"clicked\"".equals(result)){update("+1 GB angefordert – warte auf Bestätigung");h.postDelayed(()->checkSuccess(token,0),1500);}
 else if("\"success\"".equals(result))update("Bestellung erhalten");
 else if("\"wait\"".equals(result)&&attempt<4)h.postDelayed(()->inspect(token,attempt+1),1500);
 else update("Aktiv – keine verfügbare Nachbuchung erkannt");});
 }
 private void checkSuccess(int token,int attempt){if(!running||token!=generation)return;web.evaluateJavascript("document.body && document.body.innerText.includes('Bestellung erhalten')",r->{if(!running||token!=generation)return;if("true".equals(r))update("Bestellung erhalten – +1 GB angefordert");else if(attempt<6)h.postDelayed(()->checkSuccess(token,attempt+1),1000);else update("Anfrage gesendet – Bestätigung nicht erkannt");});}
 @Override public IBinder onBind(Intent i){return null;} @Override public void onDestroy(){pause();if(web!=null){if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);web.destroy();}instance=null;super.onDestroy();}
}