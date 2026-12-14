package eg.suplus.admin;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.Locale;

abstract class Ui extends Activity {
    static final int INK=0xff19181f, MUTED=0xff6a667c, PURPLE=0xff6041de, LIME=0xffd6f77e,
        BG=0xfff1eef9, WHITE=Color.WHITE, RED=0xffbb3148;
    static final int[] TONES={0xffe9e3ff,0xffddf4eb,0xffffe7d5,0xffe4effe,0xfffce0ea};
    static final int[] ACCENTS={PURPLE,0xff167960,0xffa65117,0xff3267b8,0xffa4486e};
    static final int FILL=-1, WRAP=-2;
    private Typeface regular, strong, heavy;
    LinearLayout page, root;
    ScrollView scroll;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        regular=font(440); strong=font(650); heavy=font(820);
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        getWindow().getDecorView().setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    }

    private Typeface font(int weight) {
        return new Typeface.Builder(getAssets(),"Alexandria.ttf")
            .setFontVariationSettings("'wght' "+weight).build();
    }

    int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }

    GradientDrawable bg(int color,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    <T extends View> T pad(T v,int x,int y) {
        v.setPadding(dp(x),dp(y),dp(x),dp(y));
        return v;
    }

    LinearLayout layout(boolean horizontal) {
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        l.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        return l;
    }

    LinearLayout tile(int color,int radius,int padding) {
        LinearLayout box=layout(false);
        box.setBackground(bg(color,radius));
        return pad(box,padding,padding);
    }

    TextView txt(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value);
        t.setTypeface(bold ? strong : regular);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        t.setLineSpacing(dp(2),1f);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        return t;
    }

    TextView centered(String text,int size,int color) {
        TextView t=txt(text,size,color,true);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    void add(LinearLayout parent,View view,int gap) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(FILL,WRAP);
        params.topMargin=dp(gap);
        parent.addView(view,params);
    }

    void flex(LinearLayout row,View view,int margin) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,WRAP,1);
        p.setMarginStart(dp(margin));
        row.addView(view,p);
    }

    void tap(View v,Runnable action) {
        v.setOnClickListener(view->action.run());
        v.setFocusable(true);
        v.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x21705ed5),null,bg(WHITE,17)));
    }

    ImageView icon(String name,int color,int size) {
        ImageView iv=new ImageView(this);
        iv.setImageResource(getResources().getIdentifier("ic_"+name.replace('-','_'),"drawable",getPackageName()));
        iv.setColorFilter(color);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        return iv;
    }

    ImageView iconButton(String name,String label,Runnable action) {
        ImageView iv=pad(icon(name,INK,43),10,10);
        iv.setContentDescription(label);
        iv.setBackground(bg(WHITE,23));
        tap(iv,action);
        return iv;
    }

    LinearLayout button(String label,String symbol,int color,int ink,Runnable action) {
        LinearLayout row=layout(true);
        row.setBackground(bg(color,18));
        row.setGravity(Gravity.CENTER);
        pad(row,12,10);
        row.setMinimumHeight(dp(46));
        row.addView(centered(label,14,ink));
        if (symbol!=null) {
            row.addView(new Space(this),dp(7),1);
            row.addView(icon(symbol,ink,21));
        }
        tap(row,action);
        return row;
    }

    EditText input(String hint,int type,String initial) {
        EditText edit=new EditText(this);
        edit.setInputType(type);
        edit.setSingleLine();
        edit.setTypeface(regular);
        edit.setTextSize(14);
        GradientDrawable field=bg(0xfff6f4fb,16);
        field.setStroke(dp(1),0xffdfdbed);
        edit.setBackground(field);
        edit.setHint(hint);
        edit.setContentDescription(hint);
        edit.setHintTextColor(MUTED);
        edit.setTextColor(INK);
        edit.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        edit.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        edit.setText(initial);
        edit.setMinimumHeight(dp(54));
        return pad(edit,14,8);
    }

    void screen() {
        root=layout(false);
        root.setBackgroundColor(BG);
        root.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        scroll=new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        int width=Math.min(getResources().getDisplayMetrics().widthPixels,dp(600));
        root.addView(scroll,new LinearLayout.LayoutParams(width,0,1));
        page=pad(layout(false),18,22);
        scroll.addView(page,new ScrollView.LayoutParams(FILL,WRAP));
        setContentView(root);
    }

    ImageView mark(int size) {
        ImageView image=new ImageView(this);
        image.setImageResource(getResources().getIdentifier("icon","drawable",getPackageName()));
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        return image;
    }

    View brand() {
        LinearLayout logo=layout(true);
        logo.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        logo.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        logo.addView(mark(34));
        logo.addView(new Space(this),dp(8),1);
        for (String part:new String[]{"SU","++"}) {
            TextView text=centered(part,24,part.equals("SU")?INK:PURPLE);
            text.setTypeface(heavy);
            text.setLetterSpacing(part.equals("SU")?-.055f:.035f);
            logo.addView(text);
        }
        return logo;
    }

    LinearLayout feature(int tint,int radius) {
        LinearLayout box=tile(tint,radius,18);
        GradientDrawable paint=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{Color.rgb((Color.red(tint)*3+255)/4,(Color.green(tint)*3+255)/4,
                (Color.blue(tint)*3+255)/4),tint});
        paint.setCornerRadius(dp(radius));
        box.setBackground(paint);
        return box;
    }

    ImageView symbol(String name,int index,int size) {
        ImageView glyph=pad(icon(name,ACCENTS[index%5],size),size/4,size/4);
        glyph.setBackground(bg(TONES[index%5],size/3));
        return glyph;
    }

    View badge() {
        FrameLayout art=new FrameLayout(this);
        LinearLayout card=tile(0xfff0edff,14,7);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setRotation(-13);
        LinearLayout lines=layout(false);
        for (int i=0; i<2; i++) {
            View stripe=new View(this);
            stripe.setBackground(bg(i==0?PURPLE:0xffb6a9fa,5));
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(dp(i==0?30:21),dp(4));
            params.bottomMargin=dp(5);
            lines.addView(stripe,params);
        }
        flex(card,lines,0);
        ImageView cap=pad(icon("graduation-cap",PURPLE,32),4,4);
        cap.setBackground(bg(0xffd9d2ff,13));
        card.addView(cap);
        art.addView(card,new FrameLayout.LayoutParams(dp(84),dp(56),Gravity.CENTER));
        for (int i=0;i<2;i++) {
            TextView mark=centered("+",i==0?30:25,LIME);
            mark.setTypeface(heavy);
            mark.setRotation(i==0?9:-11);
            art.addView(mark,new FrameLayout.LayoutParams(WRAP,WRAP,i==0?Gravity.LEFT|Gravity.TOP:Gravity.RIGHT|Gravity.BOTTOM));
        }
        return art;
    }

    void top(String title,Runnable back) {
        LinearLayout row=layout(true);
        row.addView(iconButton("arrow-right","رجوع",back));
        flex(row,txt(title,20,INK,true),12);
        add(page,row,0);
    }

    String formatNumber(double n) { return String.format(Locale.US,"%.2f",n); }
}
