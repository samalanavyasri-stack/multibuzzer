package org.kos.multibuzzer;
import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebView;
import android.view.WindowManager;
import fi.iki.elonen.NanoHTTPD;
import org.json.*;
import java.util.*;
import java.net.*;
import java.io.*;

public class MainActivity extends Activity {
 Server server;
 public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);try{server=new Server();server.start(5000,false);WebView w=new WebView(this);w.getSettings().setJavaScriptEnabled(true);w.getSettings().setDomStorageEnabled(true);w.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_NO_CACHE);w.clearCache(true);setContentView(w);w.loadUrl("http://127.0.0.1:8080/?host="+server.secret);}catch(Exception e){android.widget.TextView t=new android.widget.TextView(this);t.setText("Server error: "+e);setContentView(t);}}
 @Override public void onBackPressed(){new android.app.AlertDialog.Builder(this).setTitle("Close KOS MULTIBUZZER?").setMessage("Closing the app ends the active quiz session.").setNegativeButton("Stay",null).setPositiveButton("Close",(d,w)->finish()).show();}
 protected void onDestroy(){if(server!=null)server.stop();super.onDestroy();}
 String addresses(){List<String> preferred=new ArrayList<>(),other=new ArrayList<>();try{for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())){String name=n.getName().toLowerCase(Locale.US);if(!n.isUp()||n.isLoopback()||name.matches("^(rmnet|ccmni|pdp|wwan|tun|clat|v4-|lo).*"))continue;for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address&&!a.isLoopbackAddress()&&a.isSiteLocalAddress()){String url="http://"+a.getHostAddress()+":8080";if(name.matches("^(wlan|ap|swlan|wifi|softap).*"))preferred.add(url);else other.add(url);}}}catch(Exception e){}preferred.addAll(other);return android.text.TextUtils.join("  ",preferred);}
 class Server extends fi.iki.elonen.NanoWSD {
 final java.util.concurrent.CopyOnWriteArrayList<LiveSocket> sockets=new java.util.concurrent.CopyOnWriteArrayList<>();
 class LiveSocket extends fi.iki.elonen.NanoWSD.WebSocket {
 final String code,id; LiveSocket(IHTTPSession s){super(s);code=s.getParms().get("room");id=s.getParms().get("id");}
 protected void onOpen(){sockets.add(this);}
 protected void onClose(fi.iki.elonen.NanoWSD.WebSocketFrame.CloseCode c,String reason,boolean remote){sockets.remove(this);}
 protected void onMessage(fi.iki.elonen.NanoWSD.WebSocketFrame f){}
 protected void onPong(fi.iki.elonen.NanoWSD.WebSocketFrame f){}
 protected void onException(IOException e){sockets.remove(this);}
 }
 protected fi.iki.elonen.NanoWSD.WebSocket openWebSocket(IHTTPSession s){return new LiveSocket(s);}
 final java.util.concurrent.ExecutorService events=java.util.concurrent.Executors.newSingleThreadExecutor();
 void changed(String code){events.execute(()->{for(LiveSocket socket:sockets)if(code.equals(socket.code))try{socket.send("changed");}catch(IOException e){sockets.remove(socket);}});}
 @Override public void stop(){super.stop();events.shutdownNow();}
 final String secret=UUID.randomUUID().toString(); final Map<String,Room> rooms=new HashMap<>();
 Server(){super(8080);}
 class Room {boolean locked=false,firstOnly=false; long round=1,deadline=0,start=android.os.SystemClock.elapsedRealtime(); Map<String,Integer> scores=new LinkedHashMap<>(); Map<String,Long> seen=new HashMap<>(),times=new LinkedHashMap<>(); LinkedHashMap<String,String> players=new LinkedHashMap<>(); ArrayList<String> queue=new ArrayList<>();}
 Response json(JSONObject o){Response r=newFixedLengthResponse(Response.Status.OK,"application/json",o.toString());r.addHeader("Cache-Control","no-store");return r;}
 JSONObject state(Room r)throws Exception{JSONObject o=new JSONObject();o.put("locked",r.locked);o.put("addresses",addresses());o.put("players",new JSONObject(r.players));o.put("queue",new JSONArray(r.queue));o.put("firstOnly",r.firstOnly);o.put("round",r.round);o.put("scores",new JSONObject(r.scores));o.put("times",new JSONObject(r.times));o.put("remaining",r.deadline==0?-1:Math.max(0,r.deadline-android.os.SystemClock.elapsedRealtime()));JSONObject online=new JSONObject();for(String k:r.players.keySet())online.put(k,android.os.SystemClock.elapsedRealtime()-(r.seen.containsKey(k)?r.seen.get(k):0L)<5000);o.put("online",online);return o;}
 public synchronized Response serveHttp(IHTTPSession s){try{
 String path=s.getUri(); if(path.equals("/")){Response page=newChunkedResponse(Response.Status.OK,"text/html; charset=utf-8",getAssets().open("index.html"));page.addHeader("Cache-Control","no-store, no-cache, must-revalidate");return page;}
 if(path.equals("/logo.webp"))return newChunkedResponse(Response.Status.OK,"image/webp",getAssets().open("logo.webp"));
 if(path.equals("/qr.svg")){String url=s.getParms().get("url");if(url==null||url.length()>200)throw new Exception("Invalid QR URL");com.google.zxing.common.BitMatrix m=new com.google.zxing.qrcode.QRCodeWriter().encode(url,com.google.zxing.BarcodeFormat.QR_CODE,200,200);StringBuilder svg=new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 200' shape-rendering='crispEdges'><rect width='200' height='200' fill='white'/><path fill='black' d='");for(int y=0;y<200;y++)for(int x=0;x<200;x++)if(m.get(x,y))svg.append("M").append(x).append(" ").append(y).append("h1v1h-1z");svg.append("'/></svg>");return newFixedLengthResponse(Response.Status.OK,"image/svg+xml",svg.toString());}
 if(!path.equals("/api"))return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Not found");
 Map<String,String> p=s.getParms();String action=p.get("action"),code=p.get("room"),id=p.get("id");boolean host=secret.equals(p.get("host"))&&"127.0.0.1".equals(s.getRemoteIpAddress());
 if(!"state".equals(action)&&s.getMethod()!=Method.POST)throw new Exception("POST required");
 JSONObject o=new JSONObject();
 if("create".equals(action)&&host){if(rooms.size()>=50)throw new Exception("Room limit");do{code=UUID.randomUUID().toString().substring(0,6).toUpperCase(Locale.US);}while(rooms.containsKey(code));rooms.put(code,new Room());o.put("room",code);o.put("addresses",addresses());return json(o);}
 Room r=rooms.get(code);if(r==null)throw new Exception("Room not found");
 long now=android.os.SystemClock.elapsedRealtime();if(r.deadline>0&&now>=r.deadline)r.locked=true;if(r.players.containsKey(id))r.seen.put(id,now);if("join".equals(action)){if(r.players.containsKey(id)){o=state(r);o.put("id",id);return json(o);}String name=p.get("name");if(name==null||name.trim().isEmpty()||name.length()>40||r.players.size()>=100)throw new Exception("Invalid name or room full");id=UUID.randomUUID().toString();r.players.put(id,name.trim());changed(code);r.scores.put(id,0);r.seen.put(id,now);o=state(r);o.put("id",id);return json(o);}
 if("buzz".equals(action)&&r.players.containsKey(id)&&!r.locked&&!r.queue.contains(id)&&Long.toString(r.round).equals(p.get("round"))){r.queue.add(id);changed(code);r.times.put(id,now-r.start);if(r.firstOnly)r.locked=true;}
 if(host){if("lock".equals(action)){r.locked=!r.locked;changed(code);}if("reset".equals(action)){r.queue.clear();changed(code);r.times.clear();r.round++;r.locked=false;r.deadline=0;r.start=now;}if("mode".equals(action))r.firstOnly=!r.firstOnly;if("timer".equals(action)){int sec=Integer.parseInt(p.get("seconds"));if(sec<5||sec>60)throw new Exception("Invalid timer");r.deadline=now+sec*1000L;}if("score".equals(action)&&r.players.containsKey(id)){int delta=Integer.parseInt(p.get("delta"));if(delta==1||delta==-1)r.scores.put(id,r.scores.getOrDefault(id,0)+delta);}if("remove".equals(action)){String target=p.get("target");r.players.remove(target);r.queue.remove(target);r.scores.remove(target);r.seen.remove(target);r.times.remove(target);changed(code);}}
 return json(state(r));
 }catch(Exception e){try{return json(new JSONObject().put("error",e.getMessage()));}catch(Exception ignored){return newFixedLengthResponse("Error");}}}
 }
}