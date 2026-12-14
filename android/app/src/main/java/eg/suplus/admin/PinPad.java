package eg.suplus.admin;

import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import static eg.suplus.admin.Ui.*;

/** This screen only unlocks the local UI. The API always checks its own credentials. */
final class PinPad {
    private final Ui ui;
    private final ExecutorService worker;
    private final Runnable unlock;
    private final SharedPreferences attempts;
    private final char[] digits=new char[4];
    private final View[] dots=new View[4];
    private final TextView status;
    private final Runnable countdown=this::remaining;
    private int length;
    private boolean disposed, busy;

    PinPad(Ui ui,ExecutorService worker,Runnable unlock) {
        this.ui=ui;
        this.worker=worker;
        this.unlock=unlock;
        attempts=ui.getSharedPreferences("unlock_attempts",0);
        ui.screen();
        ui.scroll.setFillViewport(true);
        ui.page.setGravity(Gravity.CENTER);
        LinearLayout brand=(LinearLayout)ui.brand();
        brand.setGravity(Gravity.CENTER);
        ui.add(ui.page,brand,0);
        LinearLayout hero=ui.tile(PURPLE,28,20);
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xff8263f9,0xff6745ec,0xff5434d5});
        gradient.setCornerRadius(ui.dp(28));
        hero.setBackground(gradient);
        hero.setGravity(Gravity.CENTER);
        ImageView shield=ui.pad(ui.icon("shield-check",LIME,54),9,9);
        shield.setBackground(ui.bg(0x28ffffff,18));
        hero.addView(shield);
        ui.add(hero,ui.centered("دخول الإدارة",22,WHITE),11);
        TextView prompt=ui.txt("أدخل رمز الدخول المكوّن من ٤ أرقام",13,WHITE,false);
        prompt.setGravity(Gravity.CENTER);
        ui.add(hero,prompt,5);
        LinearLayout row=ui.layout(true);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setGravity(Gravity.CENTER);
        for (int i=0;i<dots.length;i++) {
            dots[i]=new View(ui);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ui.dp(15),ui.dp(15));
            p.setMargins(ui.dp(10),0,ui.dp(10),0);
            row.addView(dots[i],p);
        }
        ui.add(hero,row,21);
        ui.add(ui.page,hero,22);
        status=ui.centered("",13,RED);
        status.setMinHeight(ui.dp(32));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(ui.page,status,7);
        for (int r=0;r<4;r++) {
            LinearLayout keypad=ui.layout(true);
            keypad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for (int c=0;c<3;c++) {
                int key=r==3 ? (c==0?-1:c==1?0:10) : 3*r+c+1;
                LinearLayout btn=ui.layout(true);
                btn.setGravity(Gravity.CENTER);
                btn.setBackground(ui.bg(key==10?LIME:key==-1?TONES[0]:WHITE,20));
                btn.setMinimumHeight(ui.dp(61));
                if (key==10 || key==-1) {
                    btn.addView(ui.icon(key==10?"arrow-left":"erase",key==10?INK:PURPLE,25));
                    btn.setContentDescription(key==10?"دخول":"مسح آخر رقم");
                } else btn.addView(ui.centered(String.valueOf(key),23,INK));
                ui.tap(btn,()->key(key));
                if (c!=0) keypad.addView(new android.widget.Space(ui),ui.dp(10),1);
                ui.flex(keypad,btn,0);
            }
            ui.add(ui.page,keypad,10);
        }
        refresh();
        remaining();
    }

    private void refresh() {
        for (int i=0;i<4;i++) dots[i].setBackground(ui.bg(i<length ? LIME : 0x55ffffff,10));
    }

    private boolean remaining() {
        status.removeCallbacks(countdown);
        long time=attempts.getLong("until",0)-System.currentTimeMillis();
        if (time<=0 || disposed) {
            status.setText("");
            return false;
        }
        status.setTextColor(RED);
        status.setText("محاولات كثيرة. حاول بعد "+((time+999)/1000)+" ثانية");
        status.postDelayed(countdown,1000);
        return true;
    }

    private void key(int key) {
        if (busy || disposed || remaining()) return;
        if (key<0) {
            if (length>0) digits[--length]=0;
            refresh();
            return;
        }
        if (key<10 && length<4) digits[length++]=(char)('0'+key);
        refresh();
        if (length<4) {
            if (key==10) {
                status.setTextColor(RED);
                status.setText("الرمز غير صحيح. أدخل ٤ أرقام.");
            }
            return;
        }
        busy=true;
        status.setTextColor(PURPLE);
        status.setText("جارٍ التحقق…");
        char[] input=digits.clone();
        Arrays.fill(digits,'\0');
        length=0;
        worker.execute(()->{
            try {
                boolean ok=PinCode.matches(input,ui.getAssets().open("unlock.bin"));
                int count=ok?0:attempts.getInt("fails",0)+1;
                boolean blocked=count>=PinCode.MAX_TRIES;
                long until=blocked?System.currentTimeMillis()+PinCode.COOLDOWN:0;
                attempts.edit().putLong("until",until).putInt("fails",blocked?0:count).commit();
                ui.runOnUiThread(()->{
                    if (disposed || ui.isDestroyed() || ui.isFinishing()) return;
                    busy=false;
                    if (ok) {
                        dispose();
                        unlock.run();
                    } else {
                        refresh();
                        if (!remaining()) {
                            status.setTextColor(RED);
                            status.setText("رمز الدخول غير صحيح. حاول مرة تانية.");
                        }
                    }
                });
            } catch (Exception ex) {
                ui.runOnUiThread(()->{
                    if (disposed) return;
                    busy=false;
                    refresh();
                    status.setTextColor(RED);
                    status.setText("تعذّر التحقق من الرمز.");
                });
            } finally { Arrays.fill(input,'\0'); }
        });
    }

    boolean handle(int code) {
        if (code>=KeyEvent.KEYCODE_0 && code<=KeyEvent.KEYCODE_9) key(code-KeyEvent.KEYCODE_0);
        else if (code==KeyEvent.KEYCODE_DEL) key(-1);
        else if (code==KeyEvent.KEYCODE_ENTER) key(10);
        else return false;
        return true;
    }

    void dispose() {
        disposed=true;
        Arrays.fill(digits,'\0');
        status.removeCallbacks(countdown);
    }
}
