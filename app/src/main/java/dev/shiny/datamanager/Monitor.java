package dev.shiny.datamanager;
import android.app.*; import android.content.*; import android.os.*; import android.webkit.*; import android.net.Uri; import android.view.*;
public class Monitor extends Service {
 public static final String HOME="https://www.alditalk-kundenportal.de/portal/auth/uebersicht/";
 public static Monitor instance; public WebView web; public boolean running=false, loading=false; public String status="Pausiert – bitte anmelden"; public long last=0;
 private boolean inspectAfterLoad=false; private int refreshSequence=0; private int generation=0;
 private final Handler h=new Handler(Looper.getMainLooper()); private PowerManager.WakeLock lock;
 private final Runnable tick=new Runnable(){public void run(){if(!running)return; web.resumeTimers(); web.onResume(); update("Hintergrundprüfung – "+new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.GERMANY).format(new java.util.Date())); refresh(); h.postDelayed(this,50000);}};
 @Override public void onCreate(){super.onCreate();instance=this;
 NotificationManager nm=getSystemService(NotificationManager.class); nm.createNotificationChannel(new NotificationChannel("monitor","Datenmonitor",NotificationManager.IMPORTANCE_LOW));
 web=new WebView(this); web.resumeTimers(); web.onResume(); web.getSettings().setJavaScriptEnabled(true); web.getSettings().setDomStorageEnabled(true); web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false); web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW); CookieManager.getInstance().setAcceptCookie(true);
 web.setWebViewClient(new WebViewClient(){@Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap b){loading=true;} @Override public void onPageFinished(WebView v,String url){loading=false;CookieManager.getInstance().flush();if(inspectAfterLoad && running){inspectAfterLoad=false;int token=generation;h.postDelayed(()->inspect(token,0),2000);}}}); web.loadUrl(HOME);
 }
 @Override public int onStartCommand(Intent i,int flags,int id){ if(i!=null&&"pause".equals(i.getAction())){pause();return START_NOT_STICKY;} startForeground(1,notification());return START_NOT_STICKY; }
 private Notification notification(){PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT); PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Monitor.class).setAction("pause"),PendingIntent.FLAG_IMMUTABLE);return new Notification.Builder(this,"monitor").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Shiny Data Manager").setContentText(status).setContentIntent(open).setOngoing(running).addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"Pause",stop).build()).build();}
 void update(String s){status=s;getSystemService(NotificationManager.class).notify(1,notification());}
 public void start(){if(running)return;running=true; lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"shiny:monitor");lock.acquire();update("Aktiv – Refresh alle 50 Sekunden");h.post(tick);}
 public void pause(){running=false;generation++;inspectAfterLoad=false;h.removeCallbacks(tick);if(lock!=null&&lock.isHeld())lock.release();update("Pausiert");}
 public void refresh(){if(loading){update("WebView lädt noch – nächste Prüfung in 50 s");return;}String url=web.getUrl(); if(url==null)return;Uri u=Uri.parse(url);String host=u.getHost(); if(!"https".equals(u.getScheme())||host==null||!(host.equals("alditalk-kundenportal.de")||host.equals("www.alditalk-kundenportal.de"))){pause();update("Login oder externe Seite – pausiert");return;}
 final int seq=++refreshSequence; final int before=generation; final boolean[] answered={false}; h.postDelayed(()->{if(!answered[0]&&running&&seq==refreshSequence&&before==generation)update("WebView antwortet im Hintergrund nicht – bitte App öffnen");},12000); web.evaluateJavascript("(function(){return !!document.querySelector('input[type=password],input[autocomplete=one-time-code],input[type=tel],input[autocomplete=username]') || /login|anmelden|verification|otp|2fa/i.test(location.pathname) || (document.activeElement && /INPUT|TEXTAREA/.test(document.activeElement.tagName));})()", result->{answered[0]=true;if(seq!=refreshSequence||before!=generation)return;if(!"false".equals(result)){pause();update("Eingabe erkannt – bitte anmelden und erneut starten");return;}last=System.currentTimeMillis();inspectAfterLoad=running;generation++;web.reload();update(running?"Aktiv – zuletzt aktualisiert "+new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.GERMANY).format(new java.util.Date(last)):"Manuell aktualisiert");}); }
 private void inspect(int token,int attempt){
 if(!running||token!=generation||loading)return; web.resumeTimers(); web.onResume();
 String script="(function(){"+
 "if(location.protocol!=='https:'||!['www.alditalk-kundenportal.de','alditalk-kundenportal.de'].includes(location.hostname)||!location.pathname.startsWith('/portal/auth/uebersicht'))return 'auth';"+
 "const visible=e=>e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden';"+
 "if([...document.querySelectorAll('input:not([type=hidden])')].some(e=>visible(e)&&(/password|tel|one-time-code/i.test(e.type+' '+e.autocomplete)||/code|otp|tan/i.test(e.name+' '+e.id))))return 'auth';"+
 "if(document.body.innerText.includes('Bestellung erhalten'))return 'success';"+
 "if(!document.body.innerText.includes('Tarif M')||!document.body.innerText.includes('Inland'))return 'wait';"+
 "const norm=s=>(s||'').replace(/[\\s\\u200b\\u00a0]/g,'').trim();"+
 "const all=[...document.querySelectorAll('body *')].filter(e=>visible(e)&&[e.textContent,e.getAttribute('aria-label'),e.getAttribute('title')].some(t=>norm(t)==='+1GB'));"+
 "const leaves=all.filter(e=>!all.some(x=>x!==e&&e.contains(x)));"+
 "if(!leaves.length)return 'missing';"+
 "const targets=[...new Set(leaves.map(e=>{let p=e.closest('button,[role=button],a,input');if(p)return p;for(let n=e;n&&n!==document.body;n=n.parentElement){if(typeof n.onclick==='function'||getComputedStyle(n).cursor==='pointer')return n;}return e.closest('svg')||e;}))];"+
 "if(targets.length!==1)return 'ambiguous';const e=targets[0];"+
 "if(e.disabled||e.matches(':disabled')||e.closest('[aria-disabled=true],[disabled],[inert]')||getComputedStyle(e).pointerEvents==='none'||/(^|[\\s_-])disabled([\\s_-]|$)/i.test(String(e.getAttribute('class')||'')))return 'disabled';"+
 "const r=e.getBoundingClientRect();if(r.width===0||r.height===0)return 'missing';"+
 "if(typeof e.click==='function')e.click();else e.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));return 'clicked';})()";
 web.evaluateJavascript(script,result->{if(!running||token!=generation)return;
 if("\"auth\"".equals(result)){pause();update("Login / 2FA – bitte anmelden und erneut starten");}
 else if("\"clicked\"".equals(result)){update("+1 GB angefordert – warte auf Bestätigung");h.postDelayed(()->checkSuccess(token,0),1500);}
 else if("\"success\"".equals(result))update("Bestellung erhalten");
 else if(("\"wait\"".equals(result)||"\"missing\"".equals(result))&&attempt<6)h.postDelayed(()->inspect(token,attempt+1),1500);
 else if("\"disabled\"".equals(result))update("Aktiv – +1 GB deaktiviert");
 else if("\"missing\"".equals(result))update("Aktiv – +1 GB nicht gefunden");
 else if("\"ambiguous\"".equals(result))update("Aktiv – mehrere +1 GB Ziele, kein Klick");
 else update("Aktiv – Übersicht nicht erkannt: "+result);});
 }
 private void checkSuccess(int token,int attempt){if(!running||token!=generation)return;web.evaluateJavascript("document.body && document.body.innerText.includes('Bestellung erhalten')",r->{if(!running||token!=generation)return;if("true".equals(r))update("Bestellung erhalten – +1 GB angefordert");else if(attempt<6)h.postDelayed(()->checkSuccess(token,attempt+1),1000);else update("Anfrage gesendet – Bestätigung nicht erkannt");});}
 @Override public IBinder onBind(Intent i){return null;} @Override public void onDestroy(){pause();if(web!=null){if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);web.destroy();}instance=null;super.onDestroy();}
}