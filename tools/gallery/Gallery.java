package eg.suplus.admin;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs only in the isolated, offline UI build. Draws empty Android views before any lookup. */
public final class Gallery extends Instrumentation {
    private MainActivity ui;
    private String unlock;
    private boolean coreOnly;
    private int total;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        unlock=args.getString("unlock");
        coreOnly="core".equals(args.getString("mode"));
        start();
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            if (!"eg.suplus.admin.gallery".equals(getTargetContext().getPackageName()))
                throw new IllegalStateException("Unexpected target");
            ui=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitText("فتح التطبيق");
            capture("unlock");
            runOnMainSync(()->{
                for (char digit:unlock.toCharArray()) {
                    int key=KeyEvent.KEYCODE_0+digit-'0';
                    ui.onKeyDown(key,new KeyEvent(KeyEvent.ACTION_DOWN,key));
                }
                unlock=null;
            });
            waitText("دليل الخدمات");
            capture("search");
            popup("دخول الإدارة","connection");
            popup("إضافة","save");
            tap("دليل الخدمات");
            capture("overview");
            popup("حالة الربط","status");
            JSONArray groups=new JSONObject(AdminApi.readLimited(ui.getAssets().open("catalog.json"))).getJSONArray("groups");
            tap("عرض كل الأقسام  ·  "+groups.length());
            capture("services");
            for (int i=0;!coreOnly && i<groups.length();i++) {
                JSONArray group=groups.getJSONArray(i);
                tap(group.getString(1));
                waitText("الحقول المتوقعة");
                capture(group.getString(0));
                runOnMainSync(ui::onBackPressed);
                waitText("اختر قسمًا للتعرّف على محتواه");
            }
            runOnMainSync(ui::onBackPressed);
            waitText("دليل الخدمات");
            runOnMainSync(ui::onBackPressed);
            waitText("البحث عن طالب");
            result.putInt("screens",total);
            finish(Activity.RESULT_OK,result);
        } catch (Throwable error) {
            result.putString("error",error.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }

    private static View find(View v,String label) {
        if (v instanceof TextView && label.contentEquals(((TextView)v).getText())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup parent=(ViewGroup)v;
            for(int i=0;i<parent.getChildCount();i++) {
                View match=find(parent.getChildAt(i),label);
                if (match!=null) return match;
            }
        }
        return null;
    }

    private View waitText(String label) {
        long deadline=SystemClock.elapsedRealtime()+60000;
        AtomicReference<View> match=new AtomicReference<>();
        do {
            waitForIdleSync();
            runOnMainSync(()->match.set(find(ui.root,label)));
            if (match.get()!=null) return match.get();
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime()<deadline);
        throw new AssertionError("Missing view "+label);
    }

    private void tap(String label) {
        View match=waitText(label);
        runOnMainSync(()->{
            View button=match;
            while(!button.isClickable()) button=(View)button.getParent();
            button.performClick();
        });
    }

    private void popup(String label,String name) throws Exception {
        tap(label);
        waitForIdleSync();
        if (ui.sheet==null || !ui.sheet.isShowing()) throw new AssertionError("Missing dialog "+name);
        capture(name);
        runOnMainSync(()->ui.sheet.dismiss());
    }

    private void capture(String name) throws Exception {
        waitForIdleSync();
        AtomicReference<Bitmap> image=new AtomicReference<>();
        runOnMainSync(()->{
            int w=ui.root.getWidth(),h=ui.root.getHeight();
            int height=Math.max(h,ui.page.getHeight()+h-ui.scroll.getHeight());
            Bitmap bitmap=Bitmap.createBitmap(w,height,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(bitmap);
            canvas.drawColor(Ui.BG);
            // Include the complete scroll content, even when the list exceeds one viewport.
            ui.page.draw(canvas);
            for (int i=1;i<ui.root.getChildCount();i++) {
                View footer=ui.root.getChildAt(i);
                canvas.save();
                canvas.translate(footer.getLeft(),height-h+footer.getTop());
                footer.draw(canvas);
                canvas.restore();
            }
            if (ui.sheet!=null && ui.sheet.isShowing()) {
                View dialog=ui.sheet.getWindow().getDecorView();
                canvas.drawColor(0x881a1534);
                canvas.translate((w-dialog.getWidth())/2f,(height-dialog.getHeight())/2f);
                dialog.draw(canvas);
            }
            image.set(bitmap);
        });
        try (FileOutputStream out=ui.openFileOutput(name+".png",0)) {
            if (!image.get().compress(Bitmap.CompressFormat.PNG,100,out)) throw new AssertionError(name);
        } finally { image.get().recycle(); }
        Bundle progress=new Bundle();
        progress.putString("screen",name);
        sendStatus(++total,progress);
    }
}
