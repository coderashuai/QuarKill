package dev.quark.kill;
import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Bitmap;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import android.view.*;
import android.widget.*;
public final class SettingsActivity extends Activity {
 private static final int INK = Color.rgb(25, 38, 51);
 private static final int MUTED = Color.rgb(79, 96, 110);
 private static final String TARGET_VERSION = "10.22.0.1195";
 private int dp(float n) {return Math.round(n * getResources().getDisplayMetrics().density);}

 @Override protected void onResume() {
  super.onResume();
  render();
 }

 private void render() {
  ScrollView scroll = new ScrollView(this);
  scroll.setFillViewport(true);
  LinearLayout root = new LinearLayout(this);
  root.setOrientation(LinearLayout.VERTICAL);
  root.setPadding(dp(20), dp(20), dp(20), dp(28));
  root.setBackgroundColor(Color.rgb(246, 249, 250));
  scroll.addView(root);
  setContentView(scroll);

  TextView title = panelText("Quark Kill", 30, INK);
  title.setTypeface(null, android.graphics.Typeface.BOLD);
  root.addView(title);
  root.addView(panelText("模块控制面板", 16, MUTED));
  root.addView(statusCard());

  LiteConfigProvider.migrate(this);
  LinearLayout general = section(root, "模块设置");
  addSwitch(general, "enabled", "模块总开关", "暂停所有功能并保留单项设置。");
  addSwitch(general, "diagnostic", "详细调试日志", "在 LSPosed 日志中记录模块处理事件。");

  LinearLayout home = section(root, "首页精简");
  addSwitch(home, "plus", "隐藏搜索框小插件", "隐藏搜索框加号。");
  addSwitch(home, "voice", "隐藏语音搜索", "隐藏首页语音入口。");
  addSwitch(home, "camera", "隐藏相机入口", "隐藏首页扫码与相机入口。");
  addSwitch(home, "ai", "隐藏 AI 入口", "隐藏首页 AI 任务入口和引导气泡。");
  addSwitch(home, "swipe", "禁止左滑进入 AI", "在首页拦截左向切换手势。");
  addSwitch(home, "dots", "隐藏双模式指示点", "隐藏首页双模式指示器。");
  addSwitch(home, "novel", "禁用书城入口", "过滤书城工具栏、导航网格和快捷菜单入口。");
  addSwitch(home, "cloud", "隐藏底栏网盘入口", "隐藏首页底栏网盘入口。");
  addSwitch(home, "home_modules", "首页模块过滤", "隐藏生成创作、高效办公、学习教育、个性解读、边界生活和夸克日报。");

  LinearLayout profile = section(root, "我的页面");
  addSwitch(profile, "profile_ads", "我的页面广告清除", "隐藏个人中心推广横幅。");
  addSwitch(profile, "profile_welfare", "福利中心隐藏", "隐藏独立福利中心。");
  addSwitch(profile, "profile_welfare_farm", "福利与农场组合区域隐藏", "隐藏福利与农场合并卡片。");
  addSwitch(profile, "profile_novel", "我的小说入口隐藏", "关闭个人中心小说卡片。");

  LinearLayout preferences = section(root, "设置功能");
  addSwitch(preferences, "lock_ai_tasks", "锁定 AI 任务设置", "将 AI 任务偏好固定为关闭。");
  addSwitch(preferences, "lock_screenshot_tools", "锁定截图工具设置", "将截图工具偏好固定为关闭。");
  addSwitch(preferences, "lock_recent_navigation", "锁定最近导航设置", "将最近导航偏好固定为关闭。");
  addSwitch(preferences, "update", "隐藏升级推荐", "隐藏自动升级推荐弹窗。");

  LinearLayout reading = section(root, "阅读功能");
  addSwitch(reading, "summer_task", "移除夏日任务悬浮窗", "隐藏阅读页的夏日任务进度控件。");

  LinearLayout player = section(root, "播放器功能");
  addSwitch(player, "cloud_play_hint", "隐藏网盘流畅播提示", "隐藏收藏至网盘流畅播放的推荐提示。");
  unavailable(player, "画质音效相关实验性功能", "不可用。附件实现依赖会员或登录状态替换。");

  LinearLayout security = section(root, "安全功能");
  addSwitch(security, "url_security_diagnostics", "网址误拦截诊断", "记录扫描回调的结果类别。日志省略网址和域名。");
  unavailable(security, "指定网站的安全例外管理", "不可用。尚未确认可安全限定到单个域名的例外接口。添加例外会降低该网站的拦截保护。");

  LinearLayout web = section(root, "广告过滤");
  addSwitch(web, "ad_dns", "已知广告域名过滤", "仅匹配已知广告规则，覆盖 Java DNS。");
  addSwitch(web, "web_ads", "网页广告过滤", "仅匹配 Android WebView 的广告子资源请求。");

  Button reset = new Button(this);
  reset.setText("恢复默认");
  reset.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("恢复默认设置")
      .setMessage("清除自定义开关设置。")
      .setNegativeButton("取消", null)
      .setPositiveButton("恢复", (dialog, which) -> {
       LiteConfigProvider.preferences(this).edit().clear().apply();
       LiteConfigProvider.migrate(this);
       LiteConfigProvider.notifyChanged(this);
       render();
      }).show());
  root.addView(reset);
  Button support = new Button(this);
  support.setText("支持作者 · 自愿打赏");
  support.setOnClickListener(v -> showSupportDialog());
  root.addView(support);
 }

 private TextView panelText(String value, int size, int color) {
  TextView view = new TextView(this);
  view.setText(value);
  view.setTextSize(size);
  view.setTextColor(color);
  return view;
 }

 private LinearLayout statusCard() {
  LinearLayout card = new LinearLayout(this);
  card.setOrientation(LinearLayout.VERTICAL);
  card.setPadding(dp(14), dp(12), dp(14), dp(12));
  card.setBackgroundColor(Color.rgb(224, 240, 239));
  String installed;
  try {
   installed = getPackageManager().getPackageInfo("com.quark.browser", 0).versionName;
  } catch (android.content.pm.PackageManager.NameNotFoundException e) {
   installed = "未安装或不可见";
  }
  card.addView(panelText("目标版本 " + TARGET_VERSION + " · 本机 " + installed, 14, INK));
  long lastRead = getSharedPreferences("status", MODE_PRIVATE).getLong("lastRead", 0L);
  if (lastRead > 0) {
   String time = android.text.format.DateUtils.getRelativeTimeSpanString(lastRead).toString();
   card.addView(panelText("夸克最近读取模块配置 · " + time, 13, MUTED));
  } else {
   card.addView(panelText("尚未收到夸克读取配置的记录", 13, MUTED));
  }
  card.addView(panelText("在 LSPosed 启用模块并勾选夸克。已载入的卡片和菜单列表可能需要重新打开页面。", 13, MUTED));
  return card;
 }

 private LinearLayout section(LinearLayout root, String heading) {
  TextView title = panelText(heading, 17, INK);
  title.setPadding(0, dp(20), 0, dp(8));
  root.addView(title);
  LinearLayout group = new LinearLayout(this);
  group.setOrientation(LinearLayout.VERTICAL);
  group.setBackgroundColor(Color.WHITE);
  root.addView(group);
  return group;
 }

 private void addSwitch(LinearLayout group, String key, String title, String details) {
  LinearLayout row = new LinearLayout(this);
  row.setGravity(Gravity.CENTER_VERTICAL);
  row.setMinimumHeight(dp(64));
  row.setPadding(dp(12), dp(8), dp(12), dp(8));
  LinearLayout copy = new LinearLayout(this);
  copy.setOrientation(LinearLayout.VERTICAL);
  copy.addView(panelText(title, 16, INK));
  copy.addView(panelText(details, 13, MUTED));
  row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
  Switch toggle = new Switch(this);
  toggle.setContentDescription(title);
  SharedPreferences prefs = LiteConfigProvider.preferences(this);
  toggle.setChecked(ConfigFlags.value(prefs.getAll(), key));
  toggle.setOnCheckedChangeListener((button, checked) -> {
   prefs.edit().putBoolean(key, checked).apply();
   LiteConfigProvider.notifyChanged(this);
  });
  row.addView(toggle);
  group.addView(row);
 }
 private void unavailable(LinearLayout group, String title, String details) {
  TextView item = panelText(title + "\n" + details, 14, MUTED);
  item.setPadding(dp(12), dp(12), dp(12), dp(12));
  group.addView(item);
 }

 private TextView label(String value,int size){
  TextView t=new TextView(this);t.setText(value);t.setTextSize(size);
  t.setTextColor(Color.rgb(34,40,52));t.setPadding(dp(4),dp(8),dp(4),dp(8));return t;
 }
 private ImageView qrImage(String payload){
  ImageView view=new ImageView(this);
  try {
   BitMatrix matrix=new MultiFormatWriter().encode(payload,BarcodeFormat.QR_CODE,480,480);
   int w=matrix.getWidth(),h=matrix.getHeight();
   int[] pixels=new int[w*h];
   for(int y=0;y<h;y++)for(int x=0;x<w;x++)pixels[y*w+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;
   Bitmap bitmap=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
   view.setImageBitmap(bitmap);
  } catch(Throwable e){view.setContentDescription("收款二维码生成失败");android.util.Log.e("QuarkKill","QR rendering failed",e);}
  view.setAdjustViewBounds(true);view.setScaleType(ImageView.ScaleType.FIT_CENTER);
  return view;
 }
 private void showSupportDialog(){
  if(isFinishing() || isDestroyed())return;
  ScrollView scroll=new ScrollView(this);
  LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(16),dp(8),dp(16),dp(8));
  scroll.addView(body);
  body.addView(label("Quark Kill 致力于让夸克浏览器更简洁、清爽。已提供首页搜索框精简、AI 入口隐藏、小说入口精简，以及部分广告域名和网页广告请求过滤等功能。\n\n如果这些功能改善了你的使用体验，欢迎自愿打赏作者，支持后续维护与适配。打赏完全自愿，不影响任何功能。",14));
  body.addView(label("微信支付",17));
  body.addView(qrImage("wxp://f2f0wrtfJpeWX1W9fzB40NJW-R-me0VIclz9LAZUX9Z8HdpZhgWlmd8rhUjHGVbrel97"),new LinearLayout.LayoutParams(-1,dp(250)));
  body.addView(label("支付宝",17));
  body.addView(qrImage("https://qr.alipay.com/2m6134634bmmmidvja5irc0"),new LinearLayout.LayoutParams(-1,dp(250)));
  body.addView(label("感谢支持！可截图二维码后使用微信或支付宝扫一扫识别。",12));
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("支持 Quark Kill 持续维护").setView(scroll)
   .setPositiveButton("5 秒后可关闭",null).create();
  dialog.setOnShowListener(d->{
   final Button close=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
   close.setEnabled(false);
   final Handler handler=new Handler(Looper.getMainLooper());
   final long deadline=android.os.SystemClock.uptimeMillis()+5000L;
   final Runnable[] tick=new Runnable[1];
   tick[0]=()->{
    if(!dialog.isShowing())return;
    long remaining=Math.max(0L,deadline-android.os.SystemClock.uptimeMillis());
    if(remaining==0){close.setText("关闭");close.setEnabled(true);dialog.setCancelable(true);dialog.setCanceledOnTouchOutside(true);}
    else {close.setText(((remaining+999)/1000)+" 秒后可关闭");handler.postDelayed(tick[0],200L);}
   };
   tick[0].run();
  });
  dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);
  dialog.show();
  dialog.setOnKeyListener((d,key,event)->key==KeyEvent.KEYCODE_BACK &&
   (dialog.getButton(AlertDialog.BUTTON_POSITIVE)==null ||
    !dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled()));
 }

}
