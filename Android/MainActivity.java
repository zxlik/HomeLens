package cn.homelens.gallery;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.ColorStateList;
import org.videolan.libvlc.util.VLCVideoLayout;
import org.videolan.libvlc.interfaces.IMedia;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    static final int BG=0xff0e1218,CARD=0xff1a222d,FG=0xfff4f7fb,MUTED=0xffa2afc1,MINT=0xff79e6c6,GLASS=0x553c495b;
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService io=Executors.newFixedThreadPool(4), images=Executors.newFixedThreadPool(3);
    final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(16*1024*1024){
        protected int sizeOf(String key,Bitmap b){return b.getAllocationByteCount();}
    };
    SharedPreferences prefs;
    ThumbStore disk;
    String revision="",findId="";
    boolean restoring;
    String historyKey(){return "recent."+base;}
    JSONArray recent(){
        try{return new JSONArray(prefs.getString(historyKey(),"[]"));}catch(JSONException ex){return new JSONArray();}
    }
    void record(JSONObject item){
        try{
            JSONArray old=recent(),out=new JSONArray();
            JSONObject row=new JSONObject().put("id",item.getString("id")).put("name",item.getString("name"))
                .put("root",rootName).put("src",item.getString("src")).put("folder",folder).put("video",item.optBoolean("video"));
            out.put(row);
            for(int i=0;i<old.length()&&out.length()<100;i++){
                JSONObject prev=old.getJSONObject(i);
                if(!prev.optString("id").equals(row.optString("id")))out.put(prev);
            }
            prefs.edit().putString(historyKey(),out.toString()).apply();
        }catch(JSONException ignored){}
    }
    void history(){
        JSONArray list=recent();
        if(list.length()==0){msg("还没有浏览记录");return;}
        String[] names=new String[list.length()+1];names[0]="清空浏览记录";
        for(int i=0;i<list.length();i++){
            JSONObject r=list.optJSONObject(i);
            long saved=prefs.getLong("pos."+r.optString("id"),0);
            names[i+1]=(r.optBoolean("video")?"▶ "+(saved>0?time(saved)+"  ":""):"图  ")+r.optString("name");
        }
        sheet("最近浏览",names,-1,i->{
            if(i==0){
                new AlertDialog.Builder(this).setMessage("清空最近浏览列表？视频续播位置将保留。")
                    .setPositiveButton("清空",(d,j)->prefs.edit().remove(historyKey()).apply()).setNegativeButton("取消",null).show();
                return;
            }
            JSONObject r=list.optJSONObject(i-1);
            parents.clear();parentQueries.clear();query=kind="";src=r.optString("src");folder=r.optString("folder");
            rootName=r.optString("root");findId=r.optString("id");restoring=true;browse();
        });
    }
    FrameLayout root,screen;
    String base="",cookie="",src="",folder="",kind="",query="",sort="name";
    volatile int page,version;
    int next;
    final GalleryRows rows=new GalleryRows();
    final Deque<int[]> parents=new ArrayDeque<>();
    int[] restore;
    boolean loading,foreground=true;
    ListView grid;
    TextView status;
    final ArrayList<JSONObject> entries=new ArrayList<>();
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);return t;
    }
    Drawable ripple(int color,int radius){
        return new RippleDrawable(ColorStateList.valueOf(0x33ffffff),shape(color,radius),shape(Color.WHITE,radius));
    }
    TextView strong(String s,int size,int color){
        TextView t=text(s,size,color);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;
    }
    TextView btn(String s,Runnable action){
        TextView t=strong(s,14,FG);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),0,dp(10),0);
        t.setBackground(ripple(CARD,22));t.setOnClickListener(v->action.run());return t;
    }
    ImageView glyph(int id,int tint){
        ImageView v=new ImageView(this);v.setImageResource(id);v.setColorFilter(tint);v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return v;
    }
    ImageView icon(int id,String name,Runnable action){
        ImageView v=glyph(id,FG);v.setContentDescription(name);v.setBackground(ripple(0,32));
        v.setOnClickListener(x->action.run());return v;
    }
    void sheet(String title,String[] options,int active,java.util.function.IntConsumer choose){
        Dialog dialog=new Dialog(this);
        LinearLayout panel=row(true);panel.setBackground(shape(CARD,24));panel.setPadding(dp(12),dp(12),dp(12),dp(12));
        TextView h=strong(title,18,FG);h.setPadding(dp(14),0,0,0);add(panel,h,-1,44,0);
        ListView list=new ListView(this);list.setDivider(null);
        list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,options){
            public View getView(int i,View old,ViewGroup p){
                TextView item=strong(options[i],16,i==active?MINT:FG);
                item.setPadding(dp(14),0,dp(14),0);item.setBackground(ripple(i==active?0x1879e6c6:0,14));
                item.setLayoutParams(new AbsListView.LayoutParams(-1,dp(52)));return item;
            }
        });
        list.setOnItemClickListener((p,v,i,id)->{dialog.dismiss();choose.accept(i);});
        add(panel,list,-1,Math.min(options.length*52,getResources().getConfiguration().screenHeightDp/2),0);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);dialog.setContentView(panel);
        Window w=dialog.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setGravity(Gravity.BOTTOM);
        dialog.setOnDismissListener(d->{if(screen!=null)immersive(true);});
        dialog.show();w.setLayout(Math.min(dp(500),getResources().getDisplayMetrics().widthPixels-dp(20)),-2);
        if(active>0)list.setSelection(active);
    }
    LinearLayout row(boolean vertical){
        LinearLayout r=new LinearLayout(this);r.setOrientation(vertical?1:0);r.setGravity(17);return r;
    }
    void add(LinearLayout r,View v,int w,int h,float weight){
        LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(w>0?dp(w):w,h>0?dp(h):h,weight);
        a.setMargins(dp(3),dp(4),dp(3),dp(4));r.addView(v,a);
    }
    void layer(View v,int w,int h,int gravity){screen.addView(v,new FrameLayout.LayoutParams(w,h,gravity));}
    void msg(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    int insetLeft,insetRight,insetTop,insetBottom;
    public void onCreate(Bundle state){
        super.onCreate(state);disk=new ThumbStore(new File(getCacheDir(),"thumbs-v1"),3000000000L);prefs=getSharedPreferences("home",0);
        Window w=getWindow();
        if(Build.VERSION.SDK_INT>=28){
            WindowManager.LayoutParams p=w.getAttributes();
            p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(p);
        }
        if(Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(false);
        root=new FrameLayout(this);root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,i)->{
            insetLeft=i.getSystemWindowInsetLeft();insetRight=i.getSystemWindowInsetRight();
            insetTop=i.getSystemWindowInsetTop();insetBottom=i.getSystemWindowInsetBottom();
            if(Build.VERSION.SDK_INT>=28&&i.getDisplayCutout()!=null){
                DisplayCutout d=i.getDisplayCutout();
                insetLeft=Math.max(insetLeft,d.getSafeInsetLeft());insetRight=Math.max(insetRight,d.getSafeInsetRight());
                insetTop=Math.max(insetTop,d.getSafeInsetTop());insetBottom=Math.max(insetBottom,d.getSafeInsetBottom());
            }
            safeArea();return i;
        });
        setContentView(root);immersive(false);login();
        network=getSystemService(android.net.ConnectivityManager.class);
        network.registerDefaultNetworkCallback(wifiEvents,ui);
    }
    void safeArea(){
        if(root.getChildCount()>0)root.getChildAt(0).setPadding(insetLeft,insetTop,insetRight,insetBottom);
        if(screen!=null){
            header.setPadding(insetLeft+dp(6),insetTop+dp(4),insetRight+dp(6),dp(12));
            controls.setPadding(insetLeft+dp(12),dp(12),insetRight+dp(12),insetBottom+dp(6));
        }
    }
    void immersive(boolean on){
        Window w=getWindow();
        w.setStatusBarColor(on?0:BG);w.setNavigationBarColor(on?0:BG);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController c=w.getInsetsController();
            if(c!=null){
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if(on)c.hide(WindowInsets.Type.systemBars());else c.show(WindowInsets.Type.systemBars());
            }
        }else w.getDecorView().setSystemUiVisibility(on?
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION:0);
        root.requestApplyInsets();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);if(focus&&screen!=null)immersive(true);
    }
    FrameLayout banner(String title,String sub,int height){
        FrameLayout frame=new FrameLayout(this);frame.setBackground(shape(CARD,24));frame.setClipToOutline(true);
        frame.addView(new LakeView(this),new FrameLayout.LayoutParams(-1,dp(height)));
        LinearLayout label=row(true);label.setPadding(dp(20),0,dp(10),0);
        label.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=strong(title,height>120?34:20,FG);
        add(label,name,-1,height>120?54:30,0);add(label,text(sub,13,0xffbce8dc),-1,22,0);
        frame.addView(label,new FrameLayout.LayoutParams(-1,dp(height)));return frame;
    }
    EditText field(String label){
        EditText t=new EditText(this);t.setSingleLine();t.setHint(label);t.setHintTextColor(MUTED);t.setTextColor(FG);
        t.setTextSize(16);t.setBackground(shape(CARD,14));t.setPadding(dp(16),0,dp(16),0);return t;
    }
    android.net.ConnectivityManager network;
    boolean connecting,offline;
    android.net.Network lastWifi;
    final android.net.ConnectivityManager.NetworkCallback wifiEvents=new android.net.ConnectivityManager.NetworkCallback(){
        public void onLost(android.net.Network n){offline=true;lastWifi=null;}
        public void onCapabilitiesChanged(android.net.Network n,android.net.NetworkCapabilities cap){
            if(!cap.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)||isDestroyed())return;
            if(n.equals(lastWifi))return;lastWifi=n;
            boolean retry=offline;offline=false;
            if(grid==null)autoConnect();
            else if(retry&&screen==null)browse(position());
        }
    };
    void autoConnect(){
        String saved=prefs.getString("auto",""),host=prefs.getString("address","");
        if(lastWifi==null||saved.isEmpty()||host.isEmpty()||connecting||grid!=null)return;
        base="http://"+host+":19280";connecting=true;
        Consumer<String> failed=e->{connecting=false;msg("自动连接失败，可手动登录");};
        fetch(page,0,"/challenge","",nonce->{
            String proof=Vault.proof(base,saved,nonce);
            fetch(page,0,"/resume",proof,value->{connecting=false;cookie=value;browse();},failed);
        },failed);
    }
    void login(){
        connecting=false;
        closeViewer();resetPlan();thumbs.evictAll();previews.evictAll();page++;src=folder=query=kind=cookie="";entries.clear();cache.evictAll();
        root.removeAllViews();grid=null;parents.clear();parentQueries.clear();restore=null;
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        FrameLayout center=new FrameLayout(this);scroll.addView(center);root.addView(scroll);safeArea();
        LinearLayout box=row(true);box.setPadding(dp(18),dp(22),dp(18),dp(22));
        center.addView(box,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        center.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=Math.min(dp(496),r-l);
            if(width>0&&box.getLayoutParams().width!=width)box.setLayoutParams(new FrameLayout.LayoutParams(width,-2,Gravity.CENTER));
        });
        add(box,banner("拾景","H O M E L E N S",156),-1,-2,0);
        add(box,strong("连接家庭图库",23,FG),-1,50,0);
        add(box,text("手机和电脑需连接同一 Wi-Fi",14,MUTED),-1,22,0);
        EditText ip=field("如 192.168.1.10"),pass=field("固定密码或 6 位临时码");
        ip.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        ip.setRawInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        ip.setText(prefs.getString("address",""));
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        add(box,strong("电脑地址",14,FG),-1,28,0);add(box,ip,-1,54,0);
        add(box,strong("访问密码",14,FG),-1,28,0);add(box,pass,-1,54,0);
        CheckBox auto=new CheckBox(this);auto.setText("在家庭 Wi-Fi 下自动连接（仅固定密码）");auto.setTextColor(FG);
        auto.setChecked(prefs.contains("auto"));add(box,auto,-1,48,0);
        auto.setOnCheckedChangeListener((v,checked)->{if(!checked){prefs.edit().remove("auto").apply();if(connecting){page++;connecting=false;}}});
        TextView go=btn("连接图库",()->{});go.setBackground(ripple(MINT,18));go.setTextColor(BG);go.setTextSize(16);
        add(box,go,-1,54,0);
        TextView note=text("仅限可信家庭网络  ·  HTTP 明文传输",12,MUTED);
        note.setGravity(Gravity.CENTER);add(box,note,-1,34,0);
        go.setOnClickListener(v->{
            String host=ip.getText().toString().trim().replaceFirst("^http://","").replaceFirst("(:19280)?/?$","");
            if(!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")){msg("请输入电脑显示的内网 IPv4 地址");return;}
            String[] a=host.split("\\.");
            for(String k:a)if(Integer.parseInt(k)>255||!Integer.toString(Integer.parseInt(k)).equals(k)){msg("地址格式错误");return;}
            int b=Integer.parseInt(a[1]);
            if(!(a[0].equals("10")||a[0].equals("192")&&b==168||a[0].equals("172")&&b>=16&&b<=31)){msg("仅支持家庭内网地址");return;}
            base="http://"+host+":19280";String pw=pass.getText().toString();
            page++;connecting=true;auto.setEnabled(false);go.setEnabled(false);go.setText("正在连接…");
            fetch(page,0,auto.isChecked()?"/pair?remember=1":"/pair",pw,s->{
                String[] parts=s.split("\\n",2);cookie=parts[0];prefs.edit().remove("auto").putString("address",host).apply();
                ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(pass.getWindowToken(),0);
                connecting=false;
                if(auto.isChecked()){
                    if(parts.length>1)prefs.edit().putString("auto",parts[1]).apply();
                    else msg("未保存自动连接，请确认电脑版本及固定密码");
                }
                browse();},e->{connecting=false;auto.setEnabled(true);go.setEnabled(true);go.setText("连接图库");msg(e);});
        });
        pass.setOnEditorActionListener((v,id,e)->{go.performClick();return true;});
    }
    HttpURLConnection connect(String url,String auth,String body)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(6500);c.setReadTimeout(45000);
        if(!auth.isEmpty())c.setRequestProperty("Cookie",auth);
        if(body!=null){c.setRequestMethod("POST");c.setRequestProperty("X-HomeLens","1");c.setDoOutput(true);
            try(OutputStream o=c.getOutputStream()){o.write(body.getBytes("UTF-8"));}}
        return c;
    }
    interface Result{void accept(String s)throws Exception;}
    void fetch(int p,int token,String path,String body,Result done,Consumer<String> error){
        fetchAttempt(p,token,path,body,done,error,0);
    }
    void fetchAttempt(int p,int token,String path,String body,Result done,Consumer<String> error,int retry){
        String auth=cookie,url=base+path;
        io.execute(()->{
            HttpURLConnection c=null;
            try{
                c=connect(url,auth,body);int code=c.getResponseCode();
                if(code==401&&!auth.isEmpty()){ui.post(()->{if(page==p&&auth.equals(cookie)){login();if(prefs.contains("auto"))autoConnect();else msg("共享已重启，请重新连接");}});return;}
                if(code!=200)throw new IOException(code==401?"密码或配对码错误":code==429?"尝试过多，请一分钟后再试":"无法读取，请检查共享和原盘 · "+code);
                String value;
                if(path.startsWith("/pair")||path.equals("/resume")){
                    String h=c.getHeaderField("Set-Cookie");if(h==null||!h.startsWith("HomeLens="))throw new IOException("配对失败");
                    value=h.split(";")[0];
                    String key=c.getHeaderField("X-HomeLens-Remember");
                    if(key!=null&&path.equals("/pair?remember=1")){
                        try{value+="\n"+Vault.seal(url.substring(0,url.length()-path.length()),key);}catch(Exception ignored){}
                    }
                }else try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);value=out.toString("UTF-8");}
                final String s=value;
                ui.post(()->{if(p==page&&(token==0||token==version))try{done.accept(s);}catch(Exception e){error.accept("数据读取失败，请检查版本");}});
            }catch(Exception e){
                ui.post(()->{
                    if(p!=page||token!=0&&token!=version)return;
                    if(body==null&&retry<2&&(e instanceof SocketException||e instanceof SocketTimeoutException||e instanceof EOFException)){
                        ui.postDelayed(()->{
                            if(p==page&&(token==0||token==version)&&!io.isShutdown())
                                fetchAttempt(p,token,path,null,done,error,retry+1);
                        },900L*(retry+1));return;
                    }
                    error.accept(e.getClass()==IOException.class?e.getMessage():"连接失败，请检查电脑地址和网络");
                });
            }
            finally{if(c!=null)c.disconnect();}
        });
    }
    final PhotoPlan plan=new PhotoPlan();
    final ExecutorService warmer=Executors.newSingleThreadExecutor();
    // Store compressed JPEGs, not hundreds of decoded bitmaps. The PC keeps the persistent copy.
    static LruCache<String,byte[]> buffer(int mb){
        int bytes=(int)Math.min(mb*1024L*1024,Runtime.getRuntime().maxMemory()/12);
        return new LruCache<String,byte[]>(bytes){
            protected int sizeOf(String key,byte[] value){return value.length;}
        };
    }
    final LruCache<String,byte[]> thumbs=buffer(12),previews=buffer(12);
    final Set<String> triedLarge=new HashSet<>();
    volatile int generation;
    boolean warming,failedPage,backwards;
    volatile boolean flinging;
    int firstRow;
    int demanded;
    String summary="";
    final Runnable pump=this::prefetch;
    void kick(int delay){
        ui.removeCallbacks(pump);
        if(foreground&&grid!=null&&!warmer.isShutdown())ui.postDelayed(pump,delay);
    }
    void resetPlan(){
        generation++;ui.removeCallbacks(pump);plan.clear();triedLarge.clear();
        demanded=0;summary="";failedPage=false;
    }
    boolean photoFolder(){return !src.isEmpty()&&query.isEmpty()&&!"video".equals(kind);}
    void report(){
        if(refreshing)return;
        if(!photoFolder()||status==null||failedPage)return;
        int total=plan.photos.size(),done=plan.ready.size(),bad=plan.failed.size();
        if(total==0){status.setText(summary);return;}
        status.setText(next>=0?"正在读取目录  ·  已准备 "+done+" 张小图":
            done==total?summary+"  ·  小图就绪":
            "缩略图  "+done+" / "+total+(bad>0?"  ·  "+bad+" 张未能读取":"  ·  准备中"));
    }
    void prefetch(){
        if(flinging||refreshing||!photoFolder()||!foreground||grid==null||canvas!=null||warmer.isShutdown())return;
        if(!loading&&next>=0&&!failedPage&&(entries.size()<300||plan.pending.isEmpty()||
            (photo!=null&&plan.photos.tailMap(photoIndex,false).size()<2)))more();
        if(warming||demanded>0)return;
        if(photo!=null){
            for(String id:plan.nearby(photoIndex)){
                String path="/img/"+id+"/l";
                if(previews.get(path)==null&&triedLarge.add(path)){warm(-1,id,path);return;}
            }
        }
        int first=rows.first(Math.max(0,grid.getFirstVisiblePosition()));
        int last=Math.max(first,rows.last(grid.getLastVisiblePosition(),entries.size()));
        for(int count=0;count<64;count++){
            int index=plan.choose(first,last,backwards);
            if(index<0){report();if(!loading&&next>=0&&!failedPage)kick(50);return;}
            String id=plan.photos.get(index),path="/img/"+id+"/s";
            if(cache.get(path)==null&&thumbs.get(path)==null){warm(index,id,path);return;}
            plan.complete(index,id,true);
        }
        report();kick(5);
    }
    void warm(int index,String id,String path){
        boolean small=index>=0;
        int g=generation,t=version;
        String url=base+path,auth=cookie;
        warming=true;
        warmer.execute(()->{
            byte[] bytes=null;
            HttpURLConnection c=null;
            try{
                if(small)bytes=disk.get(path);
                if(bytes==null&&g==generation&&(small||t==version)){
                    c=connect(url,auth,null);c.setReadTimeout(30000);
                    try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                        byte[] buf=new byte[16384];int n;
                        while(g==generation&&(small||t==version)&&(n=in.read(buf))!=-1){
                            if(out.size()+n>(small?1024*1024:8*1024*1024))throw new IOException();
                            out.write(buf,0,n);
                        }
                        if(out.size()>2&&g==generation&&(small||t==version))bytes=out.toByteArray();
                    }
                }
            }catch(Exception|OutOfMemoryError ignored){}
            finally{if(c!=null)c.disconnect();}
            if(small&&bytes!=null)disk.put(path,bytes);
            final byte[] result=bytes;
            ui.post(()->{
                warming=false;
                if(g==generation&&(small||t==version)){
                    if(result!=null)(small?thumbs:previews).put(path,result);
                    if(small){
                        plan.complete(index,id,result!=null);report();
                        if(result!=null&&grid!=null){
                            ImageView tile=grid.findViewWithTag(path);
                            if(tile!=null&&tile.getDrawable()==null)picture(tile,path,true);
                        }
                    }
                }
                kick(12);
            });
        });
    }

    void picture(ImageView img,String path,boolean small){picture(img,path,small,false);}
    void picture(ImageView img,String path,boolean small,boolean strip){
        if(small&&path.equals(img.getTag())&&img.getDrawable()!=null)return;
        img.setTag(path);if(small){img.animate().cancel();img.setAlpha(1f);img.setImageDrawable(null);}Bitmap b=cache.get(path);
        if(small&&b!=null){img.setImageBitmap(b);return;}
        if(small&&flinging&&screen==null)return;
        int p=page,t=version;String url=base+path,auth=cookie;
        demanded++;
        (small?images:io).execute(()->{
            try{
            if(p!=page||small&&!strip&&flinging||((!small||strip)&&t!=version)||!path.equals(img.getTag()))return;
            Bitmap result=null;
            try{
                byte[] saved=(small?thumbs:previews).get(path);
                if(small&&saved==null)saved=disk.get(path);
                if(p!=page||strip&&t!=version||!path.equals(img.getTag()))return;
                HttpURLConnection c=saved==null?connect(url,auth,null):null;
                try(InputStream in=saved==null?c.getInputStream():new ByteArrayInputStream(saved)){
                    BitmapFactory.Options o=new BitmapFactory.Options();o.inPreferredConfig=small?Bitmap.Config.RGB_565:Bitmap.Config.ARGB_8888;
                    if(path.startsWith("/detail/")){
                        o.inSampleSize=1;
                        long budget=Math.min(112L<<20,Runtime.getRuntime().maxMemory()/4);
                        while(5120L*5120*4/o.inSampleSize/o.inSampleSize>budget)o.inSampleSize*=2;
                    }
                    if(small&&saved==null){
                        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
                        byte[] chunk=new byte[8192];int n;
                        while((n=in.read(chunk))!=-1){
                            if(buffer.size()+n>1048576)throw new IOException();
                            buffer.write(chunk,0,n);
                        }
                        byte[] data=buffer.toByteArray();
                        result=BitmapFactory.decodeByteArray(data,0,data.length,o);
                        if(result!=null)disk.put(path,data);
                    }else result=BitmapFactory.decodeStream(in,null,o);
                }finally{if(c!=null)c.disconnect();}
            }catch(Exception|OutOfMemoryError ignored){}
            Bitmap bitmap=result;
            ui.post(()->{if(page!=p||!path.equals(img.getTag())||(!small&&t!=version))return;
                if(!small)showHint("");
                if(bitmap!=null){if(img==photo)prefs.edit().putInt(markKey(current),100).apply();img.setImageBitmap(bitmap);if(small){cache.put(path,bitmap);img.setAlpha(.35f);img.animate().alpha(1).setDuration(145).start();}}
                else if(!small){
                    if(img.getDrawable()==null&&path.endsWith("/l"))picture(img,path.substring(0,path.length()-1)+"s",false);
                    else if(img.getDrawable()==null)showHint("图片读取失败，请检查原盘");
                    else msg("预览读取失败，已保留当前画面");
                }else img.setTag(null);});
            }finally{ui.post(()->{if(page==p){demanded--;if(demanded==0)kick(60);}});}
        });
    }


    // Read an original only when requested. Bound decoded pixels, even for a giant JPEG.
    void original(){
        final ImageView target=photo;
        if("original".equals(target.getTag()))return;
        String url=base+"/file/"+current.optString("id"),auth=cookie;
        int t=version;target.setTag("original");showHint("正在读取原图…");
        io.execute(()->{
            File tmp=null;Bitmap result=null;
            try{
                tmp=File.createTempFile("original",".img",getCacheDir());
                HttpURLConnection c=connect(url,auth,null);
                try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(tmp)){
                    byte[] buf=new byte[65536];int n;
                    while((n=in.read(buf))!=-1){if(t!=version)return;out.write(buf,0,n);}
                }finally{c.disconnect();}
                String file=tmp.getPath();
                BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
                BitmapFactory.decodeFile(file,opt);
                int sample=1;
                long max=Math.min(96L<<20,Runtime.getRuntime().maxMemory()/5);
                while((long)opt.outWidth/sample*(opt.outHeight/sample)>max/4)sample*=2;
                opt.inSampleSize=sample;opt.inJustDecodeBounds=false;
                if(t!=version)return;
                result=BitmapFactory.decodeFile(file,opt);
                if(result!=null){
                    int orientation=1;
                    try{orientation=new android.media.ExifInterface(file).getAttributeInt("Orientation",1);}catch(IOException ignored){}
                    Matrix m=new Matrix();
                    if(orientation==3||orientation==4)m.postRotate(180);
                    if(orientation==6||orientation==5)m.postRotate(90);
                    if(orientation==8||orientation==7)m.postRotate(-90);
                    if(orientation==2||orientation==4||orientation==5||orientation==7)m.postScale(-1,1);
                    if(!m.isIdentity())result=Bitmap.createBitmap(result,0,0,result.getWidth(),result.getHeight(),m,true);
                }
            }catch(Exception|OutOfMemoryError err){result=null;}
            finally{if(tmp!=null)tmp.delete();}
            Bitmap decoded=result;
            ui.post(()->{
                if(t!=version||!"original".equals(target.getTag()))return;
                showHint("");target.setTag(null);
                if(decoded!=null){target.setImageBitmap(decoded);msg("手机解码  ·  "+decoded.getWidth()+" × "+decoded.getHeight());}
                else{msg("原图无法直读，尝试高清预览");picture(target,"/detail/"+current.optString("id"),false);}
            });
        });
    }
    TextView empty;
    void showName(String label,String value){
        new AlertDialog.Builder(this).setTitle(label).setMessage(value).setPositiveButton("完成",null).show();
    }
    boolean hasFolders;
    final Deque<String> parentQueries=new ArrayDeque<>();
    final String[] sortKeys={"name","reverse","date","old"};
    final String[] sortLabels={"名称 ↑","名称 ↓","日期 ↓","日期 ↑"};
    boolean refreshing;
    void refreshDisk(){
        if(refreshing)return;
        refreshing=true;
        status.setText("正在核对电脑上的文件…");
        refreshStep(page,true);
    }
    void refreshStep(int p,boolean start){
        if(p!=page||!refreshing)return;
        fetch(p,0,"/refresh?src="+Uri.encode(src),start?"":null,s->{
            JSONObject result=new JSONObject(s);
            if(result.optBoolean("busy")){
                status.setText("刷新中 · "+result.optString("status"));
                ui.postDelayed(()->refreshStep(p,false),800);
                return;
            }
            refreshing=false;
            if(result.optBoolean("offline"))msg("硬盘离线，显示上次的文件列表");
            else if(result.optString("status").contains("未完成")||result.optString("status").contains("中断"))msg(result.optString("status"));
            if(screen==null)browse();
            else{status.setText("目录已更新 · 点击刷新");status.setOnClickListener(v->browse());}
        },e->{
            refreshing=false;
            msg(e.contains("404")?"请更新电脑端以支持硬盘刷新":e);
            if(screen==null)browse();
        });
    }
    String folderKey(String source,String path){return base+"|"+source+"|"+path;}
    String currentKey="",anchor="";
    int photoTotal;
    long seen;
    final LinkedHashMap<String,JSONObject> favorites=new LinkedHashMap<>();
    void readFavorites(){
        favorites.clear();
        try{
            JSONArray data=new JSONArray(prefs.getString("stars."+base,"[]"));
            for(int i=0;i<data.length();i++){
                JSONObject r=data.getJSONObject(i);
                favorites.put(folderKey(r.getString("src"),r.getString("folder")),r);
            }
        }catch(JSONException ignored){}
    }
    String childKey(JSONObject e){
        return e.has("online")?folderKey(e.optString("id"),""):folderKey(src,folder+e.optString("name")+"\\");
    }
    void starMenu(JSONObject e,boolean shortcut){
        String path=shortcut?e.optString("folder"):e.has("online")?"":folder+e.optString("name")+"\\";
        String source=shortcut?e.optString("src"):e.has("online")?e.optString("id"):src;
        String key=folderKey(source,path);
        JSONObject old=favorites.get(key);
        boolean pinned=old!=null&&old.optBoolean("pin");
        sheet(e.optString("name"),new String[]{old==null?"收藏文件夹":"取消收藏",pinned?"取消置顶":"置顶到首页"},-1,i->{
            try{
                if(i==0&&old!=null)favorites.remove(key);
                else favorites.put(key,new JSONObject().put("name",e.optString("name")).put("src",source)
                    .put("root",shortcut?e.optString("root"):e.has("online")?e.optString("name"):rootName)
                    .put("folder",path).put("pin",i==1&&!pinned));
                JSONArray data=new JSONArray();for(JSONObject r:favorites.values())data.put(r);
                prefs.edit().putString("stars."+base,data.toString()).apply();
                if(src.isEmpty())browse();else ((Tiles)grid.getAdapter()).notifyDataSetChanged();
            }catch(JSONException ignored){}
        });
    }
    void jump(JSONObject r,String path,String id){
        parents.clear();parentQueries.clear();query=kind="";src=r.optString("src");folder=path;
        rootName=r.optString("root");findId=id;restoring=true;browse();
    }
    void shortcuts(LinearLayout box){
        HorizontalScrollView scroller=new HorizontalScrollView(this);scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout rail=row(false);scroller.addView(rail);add(box,scroller,-1,48,0);
        add(rail,btn("最近导入",this::imports),-2,40,0);
        if(favorites.isEmpty())add(rail,text("   长按文件夹可收藏或置顶",13,MUTED),-2,40,0);
        for(boolean pin:new boolean[]{true,false})for(JSONObject r:favorites.values()){
            if(r.optBoolean("pin")!=pin)continue;
            String name=r.optString("name"),path=r.optString("folder");
            TextView chip=btn((pin?"置顶 · ":"★ ")+(path.isEmpty()?"":r.optString("root")+" / ")+name,()->jump(r,path,""));
            chip.setMaxWidth(dp(210));chip.setTextColor(pin?MINT:FG);
            chip.setOnLongClickListener(v->{starMenu(r,true);return true;});add(rail,chip,-2,40,0);
        }
    }
    void imports(){
        fetch(page,0,"/recent",null,s->{
            JSONArray data=new JSONArray(s);
            if(data.length()==0){msg("暂无新导入的文件");return;}
            String[] labels=new String[data.length()];
            for(int i=0;i<labels.length;i++){
                JSONObject r=data.getJSONObject(i);
                labels[i]=(r.optBoolean("video")?"▶ ":"图 ")+r.optString("name")+"  ·  "+r.optString("root")+" / "+r.optString("dir");
            }
            sheet("最近导入  ·  "+labels.length+" 项",labels,-1,i->{
                JSONObject r=data.optJSONObject(i);String dir=r.optString("dir");
                jump(r,dir.isEmpty()?"":dir+"\\",r.optString("id"));
            });
        },this::msg);
    }
    int[] position(){
        return grid==null||grid.getChildCount()==0?null:new int[]{grid.getFirstVisiblePosition(),grid.getChildAt(0).getTop(),rows.first(grid.getFirstVisiblePosition())};
    }
    void saveSpot(int index){
        if(currentKey.isEmpty()||index<0||index>=entries.size()||!anchor.isEmpty()||!findId.isEmpty())return;
        JSONObject e=entries.get(index);
        prefs.edit().putString("spot."+currentKey,e.optString("id","dir:"+e.optString("name"))).apply();
    }
    void browse(){browse(null);}
    void browse(int[] position){
        readFavorites();flinging=false;photoTotal=0;
        currentKey=src.isEmpty()||!query.isEmpty()?"":folderKey(src,folder)+"|"+kind+"|"+sort;
        seen=prefs.getLong("seen."+folderKey(src,folder),0);
        anchor=currentKey.isEmpty()||position!=null||restoring?"":prefs.getString("spot."+currentKey,"");
        if(!restoring)findId="";restoring=false;revision="";restore=position;rows.fullWidth=0;
        refreshing=false;resetPlan();page++;next=0;loading=false;entries.clear();root.removeAllViews();
        FrameLayout safe=new FrameLayout(this);root.addView(safe);safeArea();
        LinearLayout box=row(true);box.setPadding(dp(9),dp(4),dp(9),0);safe.addView(box);
        LinearLayout top=row(false);
        boolean home=src.isEmpty();
        if(!home||!query.isEmpty())add(top,icon(R.drawable.ic_back,"返回",this::back),44,44,0);
        String title=!query.isEmpty()?query:home?"我的图库":folder.isEmpty()?rootName:new File(folder.replace('\\','/')).getName();
        TextView h=strong(title,home?26:21,FG);h.setPadding(dp(home?6:0),0,0,0);add(top,h,0,46,1);
        if(!home){
            h.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            h.setOnClickListener(v->showName(query.isEmpty()?"当前位置":"搜索内容",
                !query.isEmpty()?query:folder.isEmpty()?rootName:rootName+" / "+folder.substring(0,folder.length()-1).replace("\\"," / ")));
        }
        if(home)add(top,btn("最近",this::history),-2,40,0);
        add(top,icon(R.drawable.ic_search,"搜索",this::search),44,44,0);
        add(top,icon(R.drawable.ic_refresh,"刷新",this::refreshDisk),44,44,0);
        box.addView(top,new LinearLayout.LayoutParams(-1,-2));
        if(home){
            FrameLayout hero=banner("已连接","电脑  ·  "+base.substring(7).replace(":19280",""),106);
            ImageView leave=icon(R.drawable.ic_logout,"断开连接",()->sheet("当前电脑  ·  "+base.substring(7),new String[]{"断开并取消自动连接","取消"},-1,i->{if(i==0){prefs.edit().remove("auto").apply();login();}}));
            leave.setBackground(ripple(0x60111a24,24));
            FrameLayout.LayoutParams end=new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.END|Gravity.CENTER_VERTICAL);
            end.rightMargin=dp(14);hero.addView(leave,end);add(box,hero,-1,-2,0);shortcuts(box);
        }else{
            LinearLayout chips=row(false);String[] keys={"","photo","video"},labels={"全部","照片","视频"};
            for(int i=0;i<3;i++){
                String k=keys[i];TextView chip=btn(labels[i],()->{if(!kind.equals(k)){kind=k;browse();}});
                chip.setPadding(0,0,0,0);chip.setSelected(kind.equals(k));
                if(chip.isSelected()){chip.setTextColor(MINT);chip.setBackground(ripple(0xff1b3836,20));}
                add(chips,chip,0,38,1);
            }
            int selected=Arrays.asList(sortKeys).indexOf(sort);
            add(chips,btn(sortLabels[selected],()->sheet("排序方式",new String[]{"名称升序","名称降序","日期从新到旧","日期从旧到新"},selected,i->{
                sort=sortKeys[i];browse();
            })),90,38,0);
            box.addView(chips,new LinearLayout.LayoutParams(-1,-2));
        }
        status=text("正在读取…",13,MUTED);status.setPadding(dp(5),0,0,0);
        status.setOnClickListener(v->{if(!loading)more();});add(box,status,-1,30,0);
        grid=new ListView(this){
            boolean scaling;
            public boolean dispatchTouchEvent(MotionEvent e){
                if(grid!=this||home)return super.dispatchTouchEvent(e);
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN)scaling=false;
                if(e.getPointerCount()>1&&!scaling){
                    scaling=true;MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);cancel.recycle();
                }
                gridScale.onTouchEvent(e);return scaling||super.dispatchTouchEvent(e);
            }
        };grid.setDivider(null);grid.setDividerHeight(dp(home?10:4));
        grid.setVerticalScrollBarEnabled(false);grid.setSelector(new ColorDrawable(0));columns();grid.setAdapter(new Tiles());
        FrameLayout feed=new FrameLayout(this);
        empty=text("正在读取…",16,MUTED);empty.setGravity(Gravity.CENTER);empty.setSingleLine(false);
        empty.setOnClickListener(v->{if(failedPage)more();});
        feed.addView(grid);feed.addView(empty);grid.setEmptyView(empty);
        grid.setOnItemLongClickListener((p,v,i,id)->{if(i>=rows.fullWidth)return false;starMenu(entries.get(i),false);return true;});
        grid.setOnItemClickListener((parent,v,i,id)->{
            if(i>=rows.fullWidth)return;
            JSONObject e=entries.get(i);
            if(e.has("online")){parents.clear();parentQueries.clear();parentQueries.push(query);query="";src=e.optString("id");rootName=e.optString("name");browse();}
            else{
                parentQueries.push(query);query="";parents.push(new int[]{grid.getFirstVisiblePosition(),grid.getChildAt(0).getTop(),i});
                folder+=e.optString("name")+"\\";
                browse();
            }
        });
        grid.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScrollStateChanged(AbsListView v,int s){if(v!=grid)return;
                if(s!=SCROLL_STATE_IDLE){restore=null;anchor="";}
                boolean was=flinging;flinging=s==SCROLL_STATE_FLING;
                if(was&&!flinging){((Tiles)grid.getAdapter()).notifyDataSetChanged();kick(40);}
                if(s==SCROLL_STATE_IDLE&&screen==null)saveSpot(rows.first(v.getFirstVisiblePosition()));}
            public void onScroll(AbsListView v,int first,int visible,int count){
                if(v==grid&&visible>0){
                    if(first!=firstRow)backwards=first<firstRow;firstRow=first;
                    if(first+visible>=count-5&&next>=0&&!loading&&!failedPage)more();
                    kick(90);
                }
            }});
        if(!home)gridPinch();
        add(box,feed,-1,0,1);more();
    }
    String rootName="";
    ScaleGestureDetector gridScale;
    void gridPinch(){
        gridScale=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){
                float factor=d.getScaleFactor();
                if(factor>.79f&&factor<1.24f)return false;
                int row=grid.pointToPosition((int)d.getFocusX(),(int)d.getFocusY());
                if(row<rows.fullWidth)return true;
                View line=grid.getChildAt(row-grid.getFirstVisiblePosition());
                if(line==null)return true;
                int item=rows.first(row),top=line.getTop();
                rows.columns=Math.max(2,Math.min(8,rows.columns+(factor>1?-1:1)));
                prefs.edit().putInt("columns."+getResources().getConfiguration().orientation,rows.columns).apply();
                ((Tiles)grid.getAdapter()).notifyDataSetChanged();grid.setSelectionFromTop(rows.rowOf(item),top);
                return true;
            }
        });
        gridScale.setQuickScaleEnabled(false);
    }
    void columns(){
        if(grid==null)return;
        int width=getResources().getConfiguration().screenWidthDp;
        rows.columns=prefs.getInt("columns."+getResources().getConfiguration().orientation,Math.max(2,Math.min(10,width/112)));
    }
    void restorePosition(){
        if(!anchor.isEmpty()){
            for(int i=0;i<entries.size();i++){
                JSONObject e=entries.get(i);
                if(anchor.equals(e.optString("id","dir:"+e.optString("name")))){
                    anchor="";grid.setSelection(rows.rowOf(i));return;
                }
            }
            if(next>=0){more();return;}
            anchor="";
        }
        if(restore==null)return;
        if(restore[2]>=entries.size()&&next>=0){more();return;}
        if(!entries.isEmpty())grid.setSelectionFromTop(Math.min(rows.count(entries.size())-1,restore[0]),restore[1]);
        restore=null;
    }
    void more(){
        if(refreshing||loading||next<0)return;loading=true;failedPage=false;
        boolean home=src.isEmpty();
        String path=home?"/info":"/browse?scope=level&src="+src+"&folder="+Uri.encode(folder)+"&q="+Uri.encode(query)+"&kind="+kind+"&sort="+sort+"&start="+next;
        fetch(page,0,path,null,s->{
            JSONObject data=new JSONObject(s);
            if(!home&&!"level".equals(data.optString("scope"))){
                loading=false;next=-1;empty.setText("请先更新电脑端至 2.1.2");status.setText("电脑端版本较旧");return;
            }
            String rev=data.optString("revision");
            if(!revision.isEmpty()&&!revision.equals(rev)){
                loading=false;next=-1;status.setText("目录已更新 · 点击刷新");status.setOnClickListener(v->browse());
                return;
            }
            revision=rev;
            hasFolders=home||data.optBoolean("hasFolders");
            for(String key:new String[]{"roots","folders","items"}){
                JSONArray arr=data.optJSONArray(key);
                if(arr!=null)for(int i=0;i<arr.length();i++){
                    JSONObject obj=arr.getJSONObject(i);
                    if(home&&!obj.optString("name").toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;
                    if(photoFolder()&&key.equals("items")&&!obj.optBoolean("video"))plan.add(entries.size(),obj.getString("id"));
                    if(!"items".equals(key))rows.fullWidth++;
                    entries.add(obj);
                }
            }
            next=data.optInt("next",-1);
            photoTotal=data.optInt("photoCount");
            if(!home&&query.isEmpty()&&kind.isEmpty()&&next<0){
                long latest=seen;
                for(JSONObject item:entries)latest=Math.max(latest,item.optLong("added"));
                prefs.edit().putLong("seen."+folderKey(src,folder),latest).apply();
            }
            status.setText(home? "共享位置    ·    "+entries.size()+" 个来源    ·    "+data.optInt("total")+" 项":
                query.isEmpty()?data.optInt("dirCount")+" 个文件夹    ·    "+data.optInt("fileCount")+" 个文件":"已显示 "+entries.size()+" 项");
            empty.setText(!query.isEmpty()?"当前层级没有匹配项":home?"电脑还未添加共享文件夹":"暂时没有符合条件的内容");
            summary=status.getText().toString();report();
            loading=false;((Tiles)grid.getAdapter()).notifyDataSetChanged();restorePosition();kick(120);
            if(!findId.isEmpty()){
                for(int k=0;k<entries.size();k++)if(findId.equals(entries.get(k).optString("id"))){
                    findId="";grid.setSelection(rows.rowOf(k));open(entries.get(k));return;
                }
                if(next>=0)more();else {findId="";msg("原文件已移动或不在图库中");}
            }
            if(pendingNext&&photo!=null)adjacent(1);
        },e->{loading=false;if(pendingNext){pendingNext=false;msg("加载失败，请再滑一次");}failedPage=true;status.setText(e+" · 点此重试");empty.setText("读取失败，轻触重试");kick(150);});
    }
    void search(){
        String scope=src.isEmpty()?"共享位置":hasFolders?"文件夹名":"文件名";
        EditText input=field(scope);input.setMinHeight(dp(52));input.setText(query);input.setSingleLine();
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        input.setSelection(input.length());
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        LinearLayout pane=row(true);pane.setPadding(dp(16),dp(12),dp(16),0);add(pane,input,-1,52,0);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("只搜本层 · "+scope)
            .setView(pane).setPositiveButton("搜索",(d,i)->{query=input.getText().toString().trim();browse();})
            .setNegativeButton("取消",null).create();
        input.setOnEditorActionListener((v,id,e)->dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick());
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();input.requestFocus();
    }
    private static final java.util.regex.Pattern NUMBER=java.util.regex.Pattern.compile("(?i)NO[.．# _-]*[0-9]+");
    CharSequence folderName(String name){
        java.util.regex.Matcher number=NUMBER.matcher(name);
        if(!number.find())return name;
        SpannableString result=new SpannableString(name);
        result.setSpan(new android.text.style.ForegroundColorSpan(MINT),number.start(),number.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }
    class Tiles extends BaseAdapter{
        public int getCount(){return rows.count(entries.size());}
        public Object getItem(int i){return entries.get(rows.first(i));}
        public long getItemId(int i){return rows.first(i);}
        public int getViewTypeCount(){return 3;}
        public int getItemViewType(int i){return i>=rows.fullWidth?2:entries.get(i).has("online")?0:1;}
        public boolean areAllItemsEnabled(){return false;}
        public boolean isEnabled(int i){return i<rows.fullWidth;}
        public View getView(int i,View old,ViewGroup parent){
            int type=getItemViewType(i);
            if(type==2)return mediaRow(rows.first(i),(LinearLayout)old);
            boolean home=type==0;
            JSONObject e=entries.get(i);
            LinearLayout tile=old==null?row(false):(LinearLayout)old;
            if(old==null){
                tile.setBackground(ripple(CARD,home?18:14));tile.setBaselineAligned(false);
                tile.setPadding(dp(10),dp(6),dp(6),dp(6));tile.setMinimumHeight(dp(home?86:70));
                ImageView logo=glyph(home?R.drawable.ic_drive:R.drawable.ic_folder,home?MINT:0xffffce83);
                if(home)logo.setBackground(shape(0xff233b3e,16));
                add(tile,logo,48,48,0);
                LinearLayout info=row(true);info.setPadding(dp(4),0,0,0);
                TextView name=strong("",home?17:16,FG),count=text("",12,MUTED);
                name.setSingleLine(false);name.setHorizontallyScrolling(false);name.setEllipsize(null);
                name.setMaxLines(Integer.MAX_VALUE);name.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                name.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
                name.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
                name.setLineSpacing(dp(2),1f);count.setPadding(0,dp(2),0,0);
                info.addView(name,new LinearLayout.LayoutParams(-1,-2));
                info.addView(count,new LinearLayout.LayoutParams(-1,-2));
                add(tile,info,0,-2,1);add(tile,glyph(R.drawable.ic_right,MUTED),18,24,0);
                tile.setLayoutParams(new AbsListView.LayoutParams(-1,-2));
            }
            if(!home){
                ImageView logo=(ImageView)tile.getChildAt(0);
                String cover=e.optString("cover","");
                if(!cover.isEmpty()&&!e.isNull("cover")){
                    logo.setColorFilter(null);logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    logo.setBackground(shape(CARD,9));logo.setClipToOutline(true);
                    picture(logo,"/img/"+cover+"/s",true);
                }else{
                    logo.setTag(null);logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                    logo.setImageResource(R.drawable.ic_folder);logo.setColorFilter(0xffffce83);
                }
            }
            LinearLayout info=(LinearLayout)tile.getChildAt(1);
            ((TextView)info.getChildAt(0)).setText(folderName(e.optString("name")));
            TextView count=(TextView)info.getChildAt(1);
            String key=childKey(e);
            boolean fresh=e.optLong("added")>prefs.getLong("seen."+key,0);
            count.setText((fresh?"● 新增   ":"")+(favorites.containsKey(key)?"★  ":"")+(home?(e.optBoolean("online")?"在线   ·   ":"离线   ·   "):"")+e.optInt("count")+" 项");
            count.setTextColor(fresh||home&&e.optBoolean("online")?MINT:MUTED);
            return tile;
        }
        View mediaRow(int first,LinearLayout line){
            if(line==null||line.getChildCount()!=rows.columns){
                line=row(false);line.setBaselineAligned(false);
                for(int col=0;col<rows.columns;col++){
                    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
                    if(col>0)p.leftMargin=dp(4);
                    line.addView(new Thumbnail(),p);
                }
            }
            for(int col=0;col<rows.columns;col++){
                Thumbnail tile=(Thumbnail)line.getChildAt(col);
                tile.bind(first+col<entries.size()?entries.get(first+col):null);
            }
            return line;
        }
    }
    class Thumbnail extends FrameLayout {
        final ImageView image=new ImageView(MainActivity.this);
        final TextView watched=text("",11,FG);
        final ProgressBar progress=new ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);
        final TextView dot=text("●",13,MINT);
        final LinearLayout shade=row(false);
        final TextView label=text("",12,FG);
        JSONObject item;
        Thumbnail(){
            super(MainActivity.this);setBackground(shape(CARD,9));setClipToOutline(true);
            addView(glyph(R.drawable.ic_image,0xff455164));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);addView(image);
            shade.setBackground(fade(false));shade.setPadding(dp(5),dp(14),dp(4),dp(5));
            shade.addView(glyph(R.drawable.ic_play,FG),new LinearLayout.LayoutParams(dp(15),dp(15)));
            label.setSingleLine(false);label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(dp(3),0,0,0);shade.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            addView(shade,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
            watched.setBackground(shape(0xcd131b24,10));watched.setPadding(dp(6),0,dp(6),0);
            FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,dp(21),Gravity.START|Gravity.TOP);
            badge.setMargins(dp(5),dp(5),0,0);addView(watched,badge);
            progress.setProgressTintList(ColorStateList.valueOf(MINT));progress.setMax(100);
            addView(progress,new FrameLayout.LayoutParams(-1,dp(6),Gravity.BOTTOM));
            addView(dot,new FrameLayout.LayoutParams(dp(22),dp(24),Gravity.END|Gravity.TOP));
            setForeground(ripple(0,9));
            setOnClickListener(v->{if(item!=null){
                if(!item.optBoolean("video")&&image.getDrawable() instanceof BitmapDrawable)
                    cache.put("/img/"+item.optString("id")+"/s",((BitmapDrawable)image.getDrawable()).getBitmap());
                open(item);
                if(photo!=null){
                    int[] a=new int[2],b=new int[2];getLocationOnScreen(a);root.getLocationOnScreen(b);
                    float scale=getWidth()/(float)Math.max(1,root.getWidth());
                    pageLayer.setScaleX(scale);pageLayer.setScaleY(scale);
                    pageLayer.setTranslationX(a[0]-b[0]+(getWidth()-root.getWidth())*.5f);
                    pageLayer.setTranslationY(a[1]-b[1]+(getHeight()-root.getHeight())*.5f);
                    pageLayer.animate().scaleX(1).scaleY(1).translationX(0).translationY(0)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator()).setDuration(240).start();
                }
            }});
            setOnLongClickListener(v->{if(item!=null)showName("文件名",item.optString("name"));return true;});
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int size=MeasureSpec.getSize(widthSpec);
            super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY));
        }
        void bind(JSONObject e){
            item=e;
            if(e==null){
                image.setTag(null);image.setImageDrawable(null);setVisibility(INVISIBLE);return;
            }
            setVisibility(VISIBLE);
            String name=e.optString("name");boolean video=e.optBoolean("video");
            setContentDescription((video?"视频 ":"照片 ")+name);
            shade.setVisibility(video||!query.isEmpty()?VISIBLE:GONE);
            shade.getChildAt(0).setVisibility(video?VISIBLE:GONE);
            int mark=prefs.getInt(markKey(e),0);
            watched.setVisibility(mark==0?GONE:VISIBLE);
            watched.setText(!video?"✓ 已看":mark==100?"✓ 看完":mark+"%");
            progress.setVisibility(video&&mark>0?VISIBLE:GONE);progress.setProgress(mark);
            dot.setVisibility(mark==0&&e.optLong("added")>seen?VISIBLE:GONE);
            label.setText(name);picture(image,"/img/"+e.optString("id")+"/s",true);
        }
    }
    GradientDrawable fade(boolean top){
        return new GradientDrawable(top?GradientDrawable.Orientation.TOP_BOTTOM:GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xd9000000,0x80000000,0x00000000});
    }
    void back(){
        if(screen!=null){closeViewer();return;}
        if(grid==null){finish();return;}
        if(!query.isEmpty())query="";
        else if(!folder.isEmpty()){
            folder=folder.substring(0,folder.lastIndexOf('\\',folder.length()-2)+1);
            query=parentQueries.isEmpty()?"":parentQueries.pop();browse(parents.poll());return;
        }
        else if(!src.isEmpty()){src=kind="";query=parentQueries.isEmpty()?"":parentQueries.pop();}
        else{moveTaskToBack(true);return;}
        browse();
    }
    @Override public void onBackPressed(){back();}
    JSONObject current;
    LinearLayout header,controls;
    TextView hint,clock,source,rotate,speed;
    ImageView play,fitButton;
    LinearLayout transport;
    SeekBar seek;
    PhotoView photo;
    ImageView neighbor;
    FrameLayout pageLayer;
    int photoIndex;
    boolean fill,manual,dragging,compatible,autoOriented;
    long resumeAt;
    LibVLC engine;
    MediaPlayer player;
    VLCVideoLayout canvas;
    ArrayList<JSONObject> episodes=new ArrayList<>();
    Runnable hide=()->bars(false);
    void bars(boolean visible){
        if(screen==null)return;
        int state=visible?View.VISIBLE:View.GONE;
        header.setVisibility(state);controls.setVisibility(state);
        if(transport!=null)transport.setVisibility(hint.getVisibility()==View.VISIBLE?View.GONE:state);
        ui.removeCallbacks(hide);
        if(visible&&!dragging&&player!=null&&player.isPlaying())ui.postDelayed(hide,3200);
    }
    final ExecutorService crops=Executors.newSingleThreadExecutor();
    class PhotoView extends ImageView {
        final PhotoTransform view=new PhotoTransform();
        // Keep an independently drawn thumbnail below the main image. Neither
        // touch transitions nor late region responses replace this fallback.
        final ImageView fallback=new ImageView(MainActivity.this);
        final ImageView detail=new ImageView(MainActivity.this);
        final Runnable refine=this::requestRegion;
        volatile int change;
        android.animation.ValueAnimator motion;
        boolean touching;
        PhotoView(){
            super(MainActivity.this);
            setScaleType(ScaleType.FIT_CENTER);
            fallback.setScaleType(ScaleType.FIT_CENTER);
            if(Build.VERSION.SDK_INT>=29){
                setForceDarkAllowed(false);fallback.setForceDarkAllowed(false);detail.setForceDarkAllowed(false);
            }
            detail.setScaleType(ScaleType.FIT_XY);
            detail.setVisibility(GONE);
        }
        void clearDetail(){
            change++;ui.removeCallbacks(refine);
            detail.animate().cancel();detail.setVisibility(GONE);detail.setImageDrawable(null);
        }
        void schedule(){
            ui.removeCallbacks(refine);
            if(detail.getVisibility()!=VISIBLE&&!touching&&motion==null&&view.zoom>=1.6f&&foreground&&photo==this&&!"original".equals(getTag()))
                ui.postDelayed(refine,260);
        }
        void updateBounds(){
            Drawable d=getDrawable();
            if(d==null||getWidth()==0||getHeight()==0)return;
            view.layout(getWidth(),getHeight(),d.getIntrinsicWidth(),d.getIntrinsicHeight());
            render();
        }
        @Override public void setImageBitmap(Bitmap value){
            if(value==null||value.isRecycled())return;
            // Very large textures can exceed a device's GPU limits. Rasterize just
            // the fitted viewport on those images and refine it using detail tiles.
            boolean huge=Math.max(value.getWidth(),value.getHeight())>4096;
            setLayerType(huge?LAYER_TYPE_SOFTWARE:LAYER_TYPE_NONE,null);
            if(fallback.getDrawable()==null)fallback.setImageBitmap(value);
            super.setImageBitmap(value);
            clearDetail();updateBounds();
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            super.onSizeChanged(w,h,ow,oh);
            cancelMotion();clearDetail();updateBounds();
        }
        void render(){
            // Fit the whole bitmap natively. Zoom only this child, never the touch target.
            if(detail.getVisibility()==VISIBLE)clearDetail();
            setScaleX(view.zoom);setScaleY(view.zoom);
            setTranslationX(view.x);setTranslationY(view.y);
            fallback.setScaleX(view.zoom);fallback.setScaleY(view.zoom);
            fallback.setTranslationX(view.x);fallback.setTranslationY(view.y);
            schedule();
        }
        void cancelMotion(){
            if(motion!=null){motion.cancel();motion=null;}
        }
        void zoomTo(float target,float fx,float fy){
            cancelMotion();clearDetail();
            float z=view.zoom,x=view.x,y=view.y;
            view.scale(target/z,fx,fy);
            float endX=target==1?0:view.x,endY=target==1?0:view.y;
            view.frame(z,x,y);
            motion=android.animation.ValueAnimator.ofFloat(0f,1f);
            motion.setDuration(z<1?210:target==1?240:285);
            motion.setInterpolator(new android.view.animation.PathInterpolator(.2f,.75f,.22f,1f));
            motion.addUpdateListener(anim->{
                if(photo!=this||motion!=anim)return;
                float f=(float)anim.getAnimatedValue();
                if(f>=1){view.frame(target,endX,endY);motion=null;}
                else view.frame(z+(target-z)*f,x+(endX-x)*f,y+(endY-y)*f);
                render();
            });
            motion.start();
        }
        void glide(float vx,float vy){
            if(view.zoom<=1.09f||motion!=null)return;
            float ox=view.x,oy=view.y;
            motion=android.animation.ValueAnimator.ofFloat(0,1);
            motion.setDuration(340);motion.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
            motion.addUpdateListener(anim->{
                if(photo!=this||motion!=anim)return;
                float f=(float)anim.getAnimatedValue();
                view.move(ox+vx*.11f*f,oy+vy*.11f*f);
                if(f>=1)motion=null;
                render();
            });
            motion.start();
        }
        void settle(){
            touching=false;
            if(motion==null&&view.zoom!=1f&&view.zoom<1.09f)zoomTo(1,getWidth()/2f,getHeight()/2f);
            else schedule();
        }
        void showRegion(Bitmap b,int[] a){
            if(view.zoom<1.6f||motion!=null||touching)return;
            float w=view.displayWidth*view.zoom,h=view.displayHeight*view.zoom;
            FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(
                Math.max(1,Math.round(w*a[2]/10000f)),Math.max(1,Math.round(h*a[3]/10000f)),Gravity.LEFT|Gravity.TOP);
            detail.setLayoutParams(box);
            detail.setTranslationX((getWidth()-w)/2+view.x+w*a[0]/10000f);
            detail.setTranslationY((getHeight()-h)/2+view.y+h*a[1]/10000f);
            detail.setImageBitmap(b);detail.setAlpha(0f);detail.setVisibility(VISIBLE);
            detail.animate().alpha(1f).setDuration(150).start();
        }
        void requestRegion(){
            int[] a=view.region();
            if(photo!=this||!foreground||a==null||touching||motion!=null||crops.isShutdown())return;
            String url=base+"/region/"+current.optString("id")+"/"+a[0]+"/"+a[1]+"/"+a[2]+"/"+a[3],auth=cookie;
            int stamp=change,t=version;
            crops.execute(()->{
                if(t!=version||stamp!=change)return;
                HttpURLConnection c=null;
                try{
                    c=connect(url,auth,null);
                    try(InputStream in=c.getInputStream()){
                        Bitmap b=BitmapFactory.decodeStream(in);
                        ui.post(()->{
                            if(photo==this&&foreground&&change==stamp&&t==version&&b!=null){
                                showRegion(b,a);
                            }
                        });
                    }
                }catch(Exception|OutOfMemoryError ignored){}
                finally{if(c!=null)c.disconnect();}
            });
        }
    }
    final AutoNext advance=new AutoNext();
    boolean listReady;
    void loadEpisodes(int t,String id,int attempt){
        fetch(page,t,"/episodes/"+id+"?scope=level&sort="+sort,null,s->{
            JSONArray list=new JSONArray(s);
            episodes.clear();
            for(int i=0;i<list.length();i++)episodes.add(list.getJSONObject(i));
            listReady=true;advanceIfReady();
        },e->{
            if(attempt==0)ui.postDelayed(()->{if(version==t)loadEpisodes(t,id,1);},800);
            else {msg("选集读取失败，点选集重试");bars(true);}
        });
    }
    void advanceIfReady(){
        if(!advance.pending||screen==null||canvas==null)return;
        int n=advance.take(foreground,listReady,index(),episodes.size());
        if(n>=0)open(episodes.get(n),true);
        else if(!advance.pending){bars(true);playIcon();msg("已播放到最后一集");}
    }
    void filmstrip(JSONObject currentPhoto){
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout strip=row(false);scroll.addView(strip);add(controls,scroll,-1,54,0);
        int index=0,center=0;
        for(int i=rows.fullWidth;i<entries.size();i++){
            JSONObject e=entries.get(i);if(e.optBoolean("video"))continue;
            if(i<=photoIndex)index++;
            if(Math.abs(i-photoIndex)>8)continue;
            ImageView tile=new ImageView(this);tile.setScaleType(ImageView.ScaleType.CENTER_CROP);
            boolean selected=e==currentPhoto;
            if(selected)center=strip.getChildCount();
            tile.setBackground(shape(selected?MINT:CARD,8));tile.setClipToOutline(true);
            int inset=dp(selected?3:1);tile.setPadding(inset,inset,inset,inset);
            tile.setContentDescription(e.optString("name"));
            if(!selected)tile.setOnClickListener(v->open(e));
            add(strip,tile,46,46,0);picture(tile,"/img/"+e.optString("id")+"/s",true,true);
        }
        int x=center*dp(46)+dp(23);
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->scroll.scrollTo(x-(r-l)/2,0));
        int loaded=0;
        for(int i=rows.fullWidth;i<entries.size();i++)if(!entries.get(i).optBoolean("video"))loaded++;
        String total=photoTotal>0?String.valueOf(photoTotal):loaded+(next<0?"":"+");
        add(controls,text(index+" / "+total+"     ·     "+details(currentPhoto),13,FG),-2,24,0);
    }
    void open(JSONObject entry){open(entry,false);}
    void open(JSONObject entry,boolean automatic){
        boolean switching=screen!=null;
        boolean hidden=photo!=null&&header.getVisibility()!=View.VISIBLE;
        boolean sameMovie=canvas!=null&&entry.optBoolean("video");
        if(switching)removeViewer();
        findId="";record(entry);triedLarge.clear();current=entry;int t=++version;
        screen=new FrameLayout(this);screen.setBackgroundColor(Color.BLACK);root.addView(screen);
        header=row(false);controls=row(true);header.setBackground(fade(true));controls.setBackground(fade(false));
        add(header,icon(R.drawable.ic_back,"返回图库",this::closeViewer),44,44,0);
        TextView title=strong(entry.optString("name"),15,FG);title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        title.setOnClickListener(v->showName("文件名",entry.optString("name")));add(header,title,0,44,1);
        String id=entry.optString("id");
        hint=text("",15,FG);hint.setSingleLine(false);hint.setGravity(Gravity.CENTER);
        hint.setBackground(shape(0xdf131b24,16));hint.setPadding(dp(20),dp(12),dp(20),dp(12));hint.setVisibility(View.GONE);
        if(entry.optBoolean("video")){
            if(!sameMovie){manual=false;fill=false;rate=1;}
            autoOriented=false;
            if(!manual&&!sameMovie)setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            canvas=new VLCVideoLayout(this);layer(canvas,-1,-1,Gravity.CENTER);
            movieControls();
            screen.addOnLayoutChangeListener((v,l,top,r,b,ol,ot,or,ob)->{
                if(t==version&&(r-l!=or-ol||b-top!=ob-ot)){
                    updateRotationLabel();
                    if(player!=null)player.updateVideoSurfaces();
                }
            });
            if(!sameMovie||!listReady||index()<0){
                episodes.clear();listReady=false;
                loadEpisodes(t,id,0);
            }
            resumeAt=automatic?0:prefs.getLong("pos."+id,0);
            requestVideo(false);
        }else{
            photoIndex=entries.indexOf(entry);anchor="";saveSpot(photoIndex);pageLayer=new FrameLayout(this);layer(pageLayer,-1,-1,Gravity.CENTER);
            photo=new PhotoView();
            if(Build.VERSION.SDK_INT>=29)pageLayer.setForceDarkAllowed(false);
            pageLayer.addView(photo.fallback,-1,-1);pageLayer.addView(photo,-1,-1);pageLayer.addView(photo.detail,1,1);
            neighbor=new ImageView(this);neighbor.setScaleType(ImageView.ScaleType.FIT_CENTER);
            neighbor.setVisibility(View.GONE);layer(neighbor,-1,-1,Gravity.CENTER);
            Bitmap thumb=cache.get("/img/"+id+"/s");
            if(thumb!=null){photo.setImageBitmap(thumb);prefs.edit().putInt(markKey(entry),100).apply();}
            else showHint("正在载入照片…");
            picture(photo,"/img/"+id+"/l",false);
            TextView fitPhoto=btn("复原",()->{
                pageLayer.animate().cancel();resetPull();pageLayer.setTranslationX(0);pageLayer.setAlpha(1);
                neighbor.setVisibility(View.GONE);photo.zoomTo(1,0,0);
            });
            fitPhoto.setBackground(ripple(GLASS,20));add(header,fitPhoto,-2,38,0);
            add(header,icon(R.drawable.ic_info,"照片信息",()->{
                Drawable image=photo.getDrawable();
                String dimensions=image==null?"":"\n当前显示  "+image.getIntrinsicWidth()+" × "+image.getIntrinsicHeight();
                new AlertDialog.Builder(this).setTitle("照片信息").setMessage(entry.optString("name")+"\n"+details(entry)+dimensions)
                    .setPositiveButton("完成",null).show();
            }),44,44,0);
            LinearLayout bottom=row(false);
            add(bottom,icon(R.drawable.ic_left,"上一张",()->adjacent(-1)),44,44,0);
            TextView hd=btn("高清",()->{showHint("正在加载高清预览…");picture(photo,"/detail/"+id,false);});
            hd.setBackground(ripple(GLASS,24));add(bottom,hd,0,42,1);
            TextView original=btn("查看原图",this::original);original.setTextColor(MINT);original.setBackground(ripple(0x55316962,24));
            add(bottom,original,0,42,1);
            add(bottom,icon(R.drawable.ic_right,"下一张",()->adjacent(1)),44,44,0);
            filmstrip(entry);
            controls.addView(bottom,new LinearLayout.LayoutParams(-1,-2));
        }
        layer(hint,-2,-2,Gravity.CENTER);layer(header,-1,-2,Gravity.TOP);layer(controls,-1,-2,Gravity.BOTTOM);
        safeArea();immersive(true);gestures();kick(120);
        if(hidden&&photo!=null)bars(false);
    }
    String details(JSONObject entry){
        return entry.optString("date")+"   ·   "+android.text.format.Formatter.formatFileSize(this,entry.optLong("size"));
    }
    boolean pendingNext;
    int nearbyIndex(int dir){
        for(int i=photoIndex+dir;i>=0&&i<entries.size();i+=dir){
            JSONObject obj=entries.get(i);
            if(obj.has("video")&&!obj.optBoolean("video"))return i;
        }
        return -1;
    }
    void slide(float delta){
        int dir=delta<0?1:-1;
        int i=nearbyIndex(dir);
        Bitmap preview=i<0?null:cache.get("/img/"+entries.get(i).optString("id")+"/s");
        if(preview==null){
            neighbor.setVisibility(View.GONE);pageLayer.setTranslationX(delta*.2f);return;
        }
        neighbor.setImageBitmap(preview);neighbor.setVisibility(View.VISIBLE);
        neighbor.setTranslationX(delta+dir*(photo.getWidth()+dp(10)));pageLayer.setTranslationX(delta);
    }
    void resetPull(){
        pageLayer.setTranslationY(0);pageLayer.setScaleX(1);pageLayer.setScaleY(1);screen.setBackgroundColor(Color.BLACK);
    }
    void resetSlide(){
        screen.setBackgroundColor(Color.BLACK);
        pageLayer.animate().translationY(0).scaleX(1).scaleY(1);
        pageLayer.animate().translationX(0).setDuration(160).start();
        if(neighbor.getVisibility()==View.VISIBLE){
            float edge=(neighbor.getTranslationX()<0?-1:1)*(photo.getWidth()+dp(10));
            neighbor.animate().translationX(edge).setDuration(160).start();
        }
    }
    void adjacent(int dir){
        pendingNext=false;
        int i=nearbyIndex(dir);
        if(i>=0){
            boolean preview=neighbor.getVisibility()==View.VISIBLE&&neighbor.getTranslationX()*dir>0&&pageLayer.getTranslationX()*dir<0;
            float offset=preview?neighbor.getTranslationX():dir*dp(56);
            open(entries.get(i));
            pageLayer.setTranslationX(offset);pageLayer.setAlpha(preview?1:.45f);
            pageLayer.animate().translationX(0).alpha(1).setDuration(180).start();
            int row=rows.rowOf(i);
            if(row<grid.getFirstVisiblePosition()||row>grid.getLastVisiblePosition())grid.setSelection(row);
            return;
        }
        resetSlide();
        if(dir>0&&next>=0){pendingNext=true;more();}else msg(dir>0?"已经是最后一张":"已经是第一张");
    }
    int track;
    boolean live,waitForFull,boost;
    boolean originalTs,probeStarted;
    long estimatedLength;
    final ExecutorService cleanup=Executors.newSingleThreadExecutor();
    void stopBoost(){
        if(!boost)return;
        boost=false;if(player!=null)player.setRate(rate);
        if(hint!=null)showHint("");
    }
    void requestVideo(boolean copy){
        advance.cancel();finished=false;live=waitForFull=false;releasePlayer();int id=++track,t=version;compatible=copy;
        bars(true);
        source.setText(copy?"兼容版":"原视频");showHint(copy?"正在准备兼容版…":"正在打开原视频…");
        seek.setEnabled(true);
        if(copy)convert(id,t,true);else ticket(id,t);
    }
    void convert(int id,int t,boolean start){
        fetch(page,t,"/convert/"+current.optString("id")+"?mode=full",start?"":null,s->{
            if(id!=track)return;
            JSONObject data=new JSONObject(s);String state=data.optString("state");
            if("ready".equals(state)){current.put("converted",true);live=false;ticket(id,t);}
            else if(!waitForFull&&resumeAt<3000&&"busy".equals(state)&&"full".equals(data.optString("type"))&&data.optBoolean("streaming")){
                live=true;seek.setEnabled(false);source.setText("边转边播");ticket(id,t);
            }
            else if("busy".equals(state)||"waiting".equals(state)){
                showHint("电脑正在准备兼容版…\n可返回浏览其他文件");
                ui.postDelayed(()->{if(t==version&&track==id)convert(id,t,state.equals("waiting"));},1800);
            }else showHint(state);
        },e->{if(id==track)showHint(e);});
    }
    void ticket(int id,int t){
        fetch(page,t,"/ticket/"+current.optString("id")+(live?"?live=1":"?copy="+(compatible?1:0)),"",s->{
            if(id!=track)return;
            String path=new JSONObject(s).getString("path");
            if(!path.startsWith(live?"/watch/":compatible?"/play/":"/file/"))throw new IOException();
            startVideo(base+path,id);
        },e->{if(id==track)showHint(e);});
    }
    void showHint(String s){
        hint.setText(s);hint.setVisibility(s.isEmpty()?View.GONE:View.VISIBLE);
        if(transport!=null)transport.setVisibility(s.isEmpty()?header.getVisibility():View.GONE);
    }
    void startVideo(String url,int id){
        try{
            originalTs=!compatible&&!live&&TsDuration.supports(current.optString("name"));
            estimatedLength=0;probeStarted=false;
            if(engine==null)engine=new LibVLC(this,new ArrayList<>(Arrays.asList("--network-caching=1400","--no-video-title-show","--no-snapshot-preview")));
            MediaPlayer mp=new MediaPlayer(engine);player=mp;
            mp.setUseOrientationFromBounds(true);
            mp.attachViews(canvas,null,false,false);
            fit();
            Media media=new Media(engine,Uri.parse(url));media.setHWDecoderEnabled(true,false);
            if(!live)media.addOption(":http-reconnect");mp.setMedia(media);media.release();
            mp.setEventListener(e->{
                if(player!=mp||track!=id)return;
                switch(e.type){
                    case MediaPlayer.Event.Playing:
                        showHint("");orientVideo();mp.setRate(rate);
                        if(originalTs&&mp.getLength()<=0){
                            if(!probeStarted)probeDuration(mp,url,id);
                        }else resumeVideo();
                        if(!foreground)mp.pause();bars(true);break;
                    case MediaPlayer.Event.EncounteredError:
                        ui.post(()->{if(player==mp&&!finished){
                            if(live){
                                resumeAt=Math.max(0,mp.getTime());waitForFull=true;live=false;seek.setEnabled(true);
                                releasePlayer();showHint("流式播放失败，等待完整兼容版");source.setText("兼容版");convert(++track,version,true);
                            }else if(!compatible){msg("直放失败，尝试兼容版");requestVideo(true);}
                            else{showHint("播放失败，请检查网络或文件");bars(true);}
                        }});break;
                    case MediaPlayer.Event.EndReached:
                        if(finished)return;
                        finished=true;advance.end();
                        prefs.edit().remove("pos."+current.optString("id")).putInt(markKey(current),100).apply();
                        ui.post(()->{if(player==mp&&id==track&&finished){
                            screen.setKeepScreenOn(false);bars(true);playIcon();advanceIfReady();
                        }});
                        break;
                }
            });
            finished=false;mp.play();screen.setKeepScreenOn(true);ui.post(tick);
        }catch(RuntimeException|LinkageError e){showHint("播放器初始化失败 · "+e.getClass().getSimpleName());}
    }
    boolean finished;
    void orientVideo(){
        if(manual||autoOriented||player==null)return;
        IMedia.VideoTrack video=player.getCurrentVideoTrack();
        if(video==null||video.width<=0||video.height<=0)return;
        autoOriented=true;
        boolean wide=VideoFrame.landscape(video.width,video.height,video.sarNum,video.sarDen,video.orientation);
        setRequestedOrientation(wide?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
    }
    void fit(){
        if(player!=null)player.setVideoScale(fill?MediaPlayer.ScaleType.SURFACE_FIT_SCREEN:MediaPlayer.ScaleType.SURFACE_BEST_FIT);
        fitButton.setImageResource(fill?R.drawable.ic_fit:R.drawable.ic_expand);
        fitButton.setContentDescription(fill?"显示完整画面":"铺满屏幕");
    }
    void updateRotationLabel(){
        rotate.setText(screen.getWidth()>screen.getHeight()?"竖屏":"横屏");
    }
    int index(){
        for(int i=0;i<episodes.size();i++)if(episodes.get(i).optString("id").equals(current.optString("id")))return i;
        return -1;
    }
    boolean episode(int dir){
        int i=index();if(i<0||i+dir<0||i+dir>=episodes.size()){msg(i<0?"正在读取选集":"已到边界");return false;}
        open(episodes.get(i+dir));return true;
    }
    void pick(){
        if(episodes.isEmpty()){msg("正在重新读取选集");loadEpisodes(version,current.optString("id"),1);return;}
        ArrayList<JSONObject> list=new ArrayList<>(episodes);String[] labels=new String[list.size()];
        for(int i=0;i<labels.length;i++)labels[i]=list.get(i).optString("name");
        int token=version;
        sheet("同文件夹视频  ·  "+labels.length,labels,index(),i->{if(token==version)open(list.get(i));});
    }
    String time(long value){
        long s=Math.max(0,value/1000);return s<3600?String.format(Locale.ROOT,"%02d:%02d",s/60,s%60)
                :String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60);
    }
    void probeDuration(MediaPlayer mp,String url,int id){
        probeStarted=true;
        io.execute(()->{
            long ms;
            try{ms=TsDuration.probe(url);}catch(IOException|RuntimeException ignored){ms=0;}
            final long result=ms;
            ui.post(()->{
                if(player!=mp||id!=track||finished)return;
                estimatedLength=result;
                resumeVideo();
            });
        });
    }
    long duration(){
        long length=player.getLength();
        return length>0?length:estimatedLength;
    }
    float fraction(){
        float f=player.getPosition();
        return f>=0&&f<=1?f:0;
    }
    long elapsed(){
        long at=player.getTime();
        if(estimatedLength>0&&player.getLength()<=0&&(at<=0||at>estimatedLength))
            return Math.round(fraction()*(double)estimatedLength);
        return Math.max(0,at);
    }
    void resumeVideo(){
        if(live){resumeAt=0;return;}
        if(resumeAt<=0)return;
        if(duration()>0)seekTo(resumeAt);
        else {player.setTime(resumeAt);resumeAt=0;}
    }
    void seekTo(long ms){
        if(player==null||live)return;
        long length=duration();
        if(length<=0)return;
        resumeAt=0;
        ms=Math.max(0,Math.min(length-1,ms));
        // Without a native length the TS demuxer can still seek by file position.
        if(originalTs&&player.getLength()<=0)player.setPosition((float)ms/length);
        else player.setTime(ms);
    }
    void seekFraction(float f){
        if(player==null||live)return;
        resumeAt=0;
        long length=duration();
        if(length>0)seekTo(Math.round(f*(double)length));
        else if(originalTs)player.setPosition(Math.max(0,Math.min(1,f)));
    }
    String percent(float f){return Math.round(f*100)+"%";}
    final Runnable tick=new Runnable(){
        public void run(){
            if(player==null||!foreground)return;
            long length=duration(),at=elapsed();
            if(!dragging){
                float progress=length>0?(float)at/length:originalTs?fraction():0;
                clock.setText(time(at)+"  /  "+(length>0?time(length):originalTs?percent(progress):"--:--"));
                seek.setProgress(Math.round(10000*progress));
            }
            if(!autoOriented&&!manual&&player.isPlaying())orientVideo();
            playIcon();screen.setKeepScreenOn(player.isPlaying());
            ui.postDelayed(this,500);
        }
    };
    void toggle(){
        if(player==null)return;
        if(finished){resumeAt=0;requestVideo(compatible);return;}
        if(player.isPlaying())player.pause();else player.play();bars(true);
    }
    float rate=1;
    void playIcon(){
        boolean playing=player!=null&&player.isPlaying();
        play.setImageResource(finished?R.drawable.ic_replay:playing?R.drawable.ic_pause:R.drawable.ic_play);
        play.setContentDescription(finished?"重播":playing?"暂停":"播放");
    }
    final LruCache<String,Bitmap> frames=new LruCache<>(12);
    ImageView previewFrame;
    String wantedFrame="";
    boolean readingFrame,frameScheduled;
    final Runnable readFrame=this::requestFrame;
    void previewAt(long ms){
        if(live||previewFrame==null||player==null||duration()<=0)return;
        long sec=Math.min(Math.max(0,ms),duration()-1)/1000;
        String path="/frame/"+current.optString("id")+"/"+sec;
        if(path.equals(wantedFrame))return;
        boolean first=wantedFrame.isEmpty();
        wantedFrame=path;
        Bitmap cached=frames.get(path);
        if(cached!=null){previewFrame.setImageBitmap(cached);previewFrame.setVisibility(View.VISIBLE);return;}
        if(!readingFrame&&!frameScheduled){frameScheduled=true;ui.postDelayed(readFrame,first?100:70);}
    }
    void requestFrame(){
        frameScheduled=false;
        if(readingFrame||wantedFrame.isEmpty()||frames.get(wantedFrame)!=null||io.isShutdown())return;
        String path=wantedFrame,url=base+path,auth=cookie;
        int t=version;readingFrame=true;
        io.execute(()->{
            Bitmap result=null;HttpURLConnection c=null;
            try{
                c=connect(url,auth,null);c.setReadTimeout(4800);
                if(c.getResponseCode()==200)try(InputStream in=c.getInputStream()){result=BitmapFactory.decodeStream(in);}
            }catch(Exception|OutOfMemoryError ignored){}
            finally{if(c!=null)c.disconnect();}
            Bitmap frame=result;
            ui.post(()->{
                readingFrame=false;
                if(version==t&&frame!=null)frames.put(path,frame);
                if(previewFrame==null||wantedFrame.isEmpty())return;
                if(version==t&&wantedFrame.equals(path)){
                    if(frame!=null)previewFrame.setImageBitmap(frame);
                    previewFrame.setVisibility(frame==null?View.GONE:View.VISIBLE);
                }else ui.postDelayed(readFrame,65);
            });
        });
    }
    void hideFrame(){
        wantedFrame="";frameScheduled=false;ui.removeCallbacks(readFrame);
        if(previewFrame!=null)previewFrame.setVisibility(View.GONE);
    }
    void movieControls(){
        previewFrame=new ImageView(this);
        previewFrame.setBackground(shape(0xf011151b,10));previewFrame.setClipToOutline(true);
        previewFrame.setVisibility(View.GONE);
        layer(previewFrame,dp(160),dp(90),Gravity.CENTER);
        previewFrame.setTranslationY(-dp(51));
        source=btn("原视频",()->{
            if(player!=null)resumeAt=elapsed();
            requestVideo(!compatible);
        });
        source.setBackground(ripple(GLASS,20));add(header,source,-2,40,0);
        source.setOnLongClickListener(v->{msg("点按可切换原视频与电脑兼容版");return true;});
        rotate=btn("竖屏",()->{
            manual=true;
            setRequestedOrientation(screen.getWidth()>screen.getHeight()?ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT:ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            bars(true);
        });
        rotate.setBackground(ripple(0x80315550,22));rotate.setTextColor(MINT);add(header,rotate,-2,40,0);

        transport=row(false);
        play=icon(R.drawable.ic_play,"播放",this::toggle);play.setBackground(ripple(MINT,34));play.setColorFilter(BG);
        play.setScaleType(ImageView.ScaleType.FIT_CENTER);play.setPadding(dp(15),dp(15),dp(15),dp(15));
        ImageView prev=icon(R.drawable.ic_prev,"上一集",()->episode(-1)),nextButton=icon(R.drawable.ic_next,"下一集",()->episode(1));
        prev.setBackground(ripple(0x77000000,26));nextButton.setBackground(ripple(0x77000000,26));
        add(transport,prev,48,48,0);add(transport,new Space(this),10,1,0);add(transport,play,64,64,0);
        add(transport,new Space(this),10,1,0);add(transport,nextButton,48,48,0);
        layer(transport,-2,-2,Gravity.CENTER);

        clock=text("00:00  /  00:00",12,FG);clock.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);seek=new SeekBar(this);seek.setMax(10000);
        seek.setProgressTintList(ColorStateList.valueOf(MINT));seek.setThumbTintList(ColorStateList.valueOf(MINT));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;ui.removeCallbacks(hide);}
            public void onProgressChanged(SeekBar s,int v,boolean user){
                if(user&&player!=null){
                    long length=duration(),target=length*v/10000;
                    if(length>0){clock.setText(time(target)+"  /  "+time(length));previewAt(target);}
                    else if(originalTs)clock.setText(percent(v/10000f));
                }
            }
            public void onStopTrackingTouch(SeekBar s){
                hideFrame();dragging=false;seekFraction(s.getProgress()/10000f);bars(true);
            }
        });
        controls.addView(seek,new LinearLayout.LayoutParams(-1,dp(36)));
        LinearLayout r=row(false);
        add(r,clock,0,40,1);
        String[] labels={"0.5×","1×","1.25×","1.5×","2×"};
        float[] rates={.5f,1,1.25f,1.5f,2};
        speed=btn("倍速",()->{
            int selected=1;for(int i=0;i<rates.length;i++)if(rate==rates[i])selected=i;
            sheet("播放速度",labels,selected,i->{
                rate=rates[i];if(player!=null)player.setRate(rate);speed.setText(labels[i]);bars(true);
            });
        });
        for(int i=0;i<rates.length;i++)if(rate==rates[i]&&rate!=1)speed.setText(labels[i]);
        speed.setBackground(ripple(0,16));add(r,speed,-2,42,0);
        TextView pick=btn("选集",this::pick);pick.setBackground(ripple(0,16));add(r,pick,-2,42,0);
        fitButton=icon(R.drawable.ic_expand,"铺满屏幕",()->{fill=!fill;fit();msg(fill?"铺满屏幕，边缘可能裁切":"完整画面");bars(true);});
        add(r,fitButton,44,44,0);
        controls.addView(r,new LinearLayout.LayoutParams(-1,-2));
    }
    void skip(boolean forward){
        if(live){msg("转码完成后重新打开即可跳转");return;}
        if(player==null)return;
        if(duration()>0){
            seekTo(elapsed()+(forward?10000:-10000));msg(forward?"快进 10 秒":"后退 10 秒");
        }else if(originalTs){
            seekFraction(fraction()+(forward ? .01f : -.01f));msg(forward?"快进 1%":"后退 1%");
        }
        bars(true);
    }
    void gestures(){
        int t=version;
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            float lastX,lastY;
            public boolean onScaleBegin(ScaleGestureDetector d){
                lastX=d.getFocusX();lastY=d.getFocusY();
                return version==t&&photo!=null;
            }
            public boolean onScale(ScaleGestureDetector d){
                if(version==t&&photo!=null){
                    float fx=d.getFocusX(),fy=d.getFocusY();
                    photo.view.pinch(d.getScaleFactor(),fx,fy,fx-lastX,fy-lastY);
                    lastX=fx;lastY=fy;photo.render();
                }
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        GestureDetector tap=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){
                if(version==t&&photo!=null)photo.glide(vx,vy);
                return true;
            }
            public boolean onSingleTapConfirmed(MotionEvent e){if(version==t)bars(header.getVisibility()!=0);return true;}
            public void onLongPress(MotionEvent e){
                if(version==t&&player!=null&&player.isPlaying()&&!dragging){
                    boost=true;player.setRate(2f);showHint("2× 快进  ·  松手恢复");
                }
            }
            public boolean onDoubleTap(MotionEvent e){
                if(version!=t)return true;
                if(photo!=null){
                    photo.zoomTo(photo.view.zoom>1.01f?1f:2.75f,e.getX(),e.getY());
                }else if(e.getX()<screen.getWidth()*.28f||e.getX()>screen.getWidth()*.72f){
                    boolean forward=e.getX()>screen.getWidth()/2f;
                    skip(forward);
                }else toggle();
                return true;
            }
        });
        View surface=screen;
        surface.setOnTouchListener(new View.OnTouchListener(){
            float x,y,px,py,startFraction,targetFraction;long start,target;boolean multi,swipe,vertical,byFraction;
            float brightness;int volume;android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);
            public boolean onTouch(View v,MotionEvent e){
                if(version!=t)return true;
                if(photo!=null&&(e.getActionMasked()==MotionEvent.ACTION_DOWN||e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN)){
                    photo.cancelMotion();photo.touching=true;photo.change++;ui.removeCallbacks(photo.refine);
                    // Keep the previous detail until the first actual movement.
                }
                pinch.onTouchEvent(e);tap.onTouchEvent(e);
                if(photo!=null&&(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL))photo.settle();
                float dx=e.getX()-x,dy=e.getY()-y;
                if(boost){
                    if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)stopBoost();
                    return true;
                }
                if(e.getPointerCount()>1&&!multi){
                    multi=true;hideFrame();if(photo!=null){pageLayer.animate().cancel();resetPull();pageLayer.setTranslationX(0);neighbor.setVisibility(View.GONE);}
                }
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        x=e.getX();y=e.getY();swipe=multi=vertical=false;
                        if(player!=null){
                            brightness=getWindow().getAttributes().screenBrightness;
                            if(brightness<0)brightness=android.provider.Settings.System.getInt(getContentResolver(),"screen_brightness",128)/255f;
                            volume=audio.getStreamVolume(3);
                        }
                        start=player==null?0:elapsed();
                        byFraction=player!=null&&originalTs&&duration()<=0;
                        if(byFraction)startFraction=fraction();
                        if(photo!=null){
                            pageLayer.animate().cancel();resetPull();pageLayer.setTranslationX(0);pageLayer.setAlpha(1);
                            neighbor.animate().cancel();neighbor.setVisibility(View.GONE);
                            px=photo.view.x;py=photo.view.y;
                        }break;
                    case MotionEvent.ACTION_MOVE:
                        if(multi||(photo!=null&&photo.motion!=null))break;
                        if(player!=null&&!swipe&&(vertical||Math.abs(dy)>dp(16)&&Math.abs(dy)>Math.abs(dx)*1.4f)){
                            vertical=true;float diff=-dy/v.getHeight();
                            if(x<v.getWidth()/2f){
                                WindowManager.LayoutParams a=getWindow().getAttributes();
                                a.screenBrightness=Math.min(1,Math.max(.03f,brightness+diff));
                                getWindow().setAttributes(a);showHint("亮度  "+Math.round(a.screenBrightness*100)+"%");
                            }else{
                                int max=audio.getStreamMaxVolume(3);
                                int level=Math.max(0,Math.min(max,volume+Math.round(diff*max)));
                                try{audio.setStreamVolume(3,level,0);showHint("音量  "+audio.getStreamVolume(3)+" / "+max);}
                                catch(SecurityException ignored){showHint("请用音量键调节");}
                            }
                            break;
                        }
                        if(photo!=null&&photo.view.zoom>1){
                            photo.view.move(px+dx,py+dy);photo.render();
                        }else if(photo!=null&&(pageLayer.getTranslationY()>0||dy>dp(12)&&dy>Math.abs(dx)*1.4f)){
                            float pull=Math.max(0,dy),fraction=Math.min(1,pull/Math.max(1,v.getHeight()));
                            neighbor.setVisibility(View.GONE);pageLayer.setTranslationX(0);pageLayer.setTranslationY(pull);
                            pageLayer.setScaleX(1-.35f*fraction);pageLayer.setScaleY(1-.35f*fraction);
                            screen.setBackgroundColor(Color.argb(Math.max(30,255-(int)(480*fraction)),0,0,0));
                        }else if(photo!=null&&Math.abs(dx)>dp(8)&&Math.abs(dx)>Math.abs(dy)*1.5){
                            slide(dx);
                        }else if(player!=null&&!live&&(byFraction||duration()>0)&&(swipe||Math.abs(dx)>dp(13)&&Math.abs(dx)>Math.abs(dy)*1.4)){
                            swipe=true;
                            if(byFraction){
                                targetFraction=Math.max(0,Math.min(1,startFraction+dx/v.getWidth()));
                                showHint(percent(targetFraction));break;
                            }
                            long len=duration();
                            target=Math.max(0,Math.min(len-1,start+(long)(dx/v.getWidth()*Math.min(180000,len))));
                            previewAt(target);showHint((target>=start?"+":"−")+Math.abs(target-start)/1000+" 秒\n"+time(target)+"  /  "+time(len));
                        }break;
                    case MotionEvent.ACTION_CANCEL:hideFrame();if(vertical||swipe)showHint("");if(photo!=null)resetSlide();break;
                    case MotionEvent.ACTION_UP:
                        hideFrame();
                        if(photo!=null&&!multi&&pageLayer.getTranslationY()>0){
                            if(dy>Math.min(dp(120),v.getHeight()*.18f))
                                pageLayer.animate().translationY(v.getHeight()).alpha(0).setDuration(160)
                                    .withEndAction(()->{if(version==t)closeViewer();}).start();
                            else resetSlide();
                        }else if(vertical)showHint("");else if(swipe){
                            showHint("");if(!multi){if(byFraction)seekFraction(targetFraction);else seekTo(target);}
                        }
                        else if(!multi&&photo!=null&&photo.view.zoom==1&&Math.abs(dx)>dp(48)&&Math.abs(dx)>Math.abs(dy)*1.5)adjacent(dx<0?1:-1);
                        else if(photo!=null)resetSlide();
                }
                return true;
            }
        });
    }
    String markKey(JSONObject e){return "viewed."+base+"."+e.optString("id");}
    void remember(){
        if(player==null||finished||resumeAt>0)return;
        long at=elapsed(),length=duration();
        if(at<=0)return;
        SharedPreferences.Editor edit=prefs.edit();
        if(at>3000)edit.putLong("pos."+current.optString("id"),at);
        if(length>0)edit.putInt(markKey(current),(int)Math.min(99,Math.max(1,at*100/length)));
        edit.apply();
    }
    void releasePlayer(){
        ui.removeCallbacks(tick);ui.removeCallbacks(hide);
        boost=false;MediaPlayer old=player;player=null;
        if(old!=null){screen.setKeepScreenOn(false);old.setEventListener(null);old.detachViews();cleanup.execute(()->{try{old.stop();}finally{old.release();}});}
    }
    void removeViewer(){
        hideFrame();previewFrame=null;frames.evictAll();
        advance.cancel();version++;track++;remember();releasePlayer();dragging=false;pendingNext=false;
        if(photo!=null){photo.cancelMotion();photo.clearDetail();pageLayer.animate().cancel();pageLayer=null;}root.removeView(screen);screen=null;photo=null;neighbor=null;canvas=null;transport=null;
        header=controls=null;hint=clock=source=rotate=speed=null;play=fitButton=null;seek=null;
    }
    void closeViewer(){
        if(screen==null)return;
        if(photo!=null&&grid!=null&&photoIndex>=0){
            int row=rows.rowOf(photoIndex);
            if(row<grid.getFirstVisiblePosition()||row>grid.getLastVisiblePosition())grid.setSelectionFromTop(row,grid.getHeight()/3);
        }
        removeViewer();if(grid!=null)((Tiles)grid.getAdapter()).notifyDataSetChanged();WindowManager.LayoutParams a=getWindow().getAttributes();a.screenBrightness=-1;getWindow().setAttributes(a);immersive(false);kick(100);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }
    @Override public void onConfigurationChanged(Configuration c){
        super.onConfigurationChanged(c);
        if(grid==null)return;
        int anchor=rows.first(Math.max(0,grid.getFirstVisiblePosition()));
        columns();((Tiles)grid.getAdapter()).notifyDataSetChanged();
        if(anchor<entries.size())grid.setSelection(rows.rowOf(anchor));
    }
    @Override protected void onPause(){hideFrame();foreground=false;stopBoost();generation++;ui.removeCallbacks(pump);remember();if(player!=null&&player.isPlaying()){player.pause();bars(true);}super.onPause();}
    @Override protected void onResume(){super.onResume();foreground=true;advanceIfReady();ui.removeCallbacks(tick);if(player!=null)ui.post(tick);triedLarge.clear();kick(140);}
    @Override protected void onDestroy(){if(network!=null)network.unregisterNetworkCallback(wifiEvents);page++;generation++;crops.shutdownNow();warmer.shutdownNow();closeViewer();ui.removeCallbacksAndMessages(null);io.shutdownNow();images.shutdownNow();if(engine!=null)cleanup.execute(engine::release);cleanup.shutdown();super.onDestroy();}
}
