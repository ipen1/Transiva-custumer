package com.transiva.app;

/** Pure color policy, shared with regression tests. Alpha is kept separate from color meaning. */
final class CustomerThemeColors {
    static final int PAGE=0xff091625, CARD=0xff122235, SOFT=0xff172b42, BORDER=0xff2d435c;
    static final int TEXT=0xffeef5ff, MUTED=0xffb8c8db, ACCENT=0xff78baff;
    static final int LIGHT_PAGE=0xfff4f7fb, LIGHT_SOFT=0xffe8f1fd;
    static final int PEARL=0xfff7faff, INK=0xff102b4e, LIGHT_MUTED=0xff50627a;
    static final int PRIMARY_BLUE=0xff105ac0;
    static final int AMOUNT_GOLD=0xffffdfa0, AMOUNT_GOLD_HIGHLIGHT=0xffffedb9, AMOUNT_GOLD_BOTTOM=0xffe8a945;
    private CustomerThemeColors() { }
    static int r(int c){return c>>16&255;}static int g(int c){return c>>8&255;}static int b(int c){return c&255;}
    static int alpha(int c){return c>>>24;}
    static int composite(int fg,int bg) {
        int a=alpha(fg), inv=255-a;
        return 0xff000000|((r(fg)*a+r(bg)*inv)/255)<<16|((g(fg)*a+g(bg)*inv)/255)<<8|(b(fg)*a+b(bg)*inv)/255;
    }
    static int surface(int c,int depth) {
        if(alpha(c)<180)return c;
        int max=Math.max(r(c),Math.max(g(c),b(c))), min=Math.min(r(c),Math.min(g(c),b(c)));
        if(min<170)return c; // Preserve brand surfaces, media, and existing dark surfaces.
        if(r(c)>g(c)+8 && g(c)>b(c)+8)return 0xff3c2d19; // warm/gold
        if(g(c)>r(c)+7 && g(c)>b(c)+3)return 0xff12382f; // positive
        if(r(c)>g(c)+4 && r(c)>b(c)+2)return 0xff40232d; // warning/error
        if(max-min<75)return depth<=2?PAGE:(min>235?CARD:SOFT);
        return c;
    }
    /** Restrict light refinements to neutral blue surfaces; never alter semantic or brand fills. */
    static int lightSurface(int c,int depth) {
        if(alpha(c)!=255)return c;
        if(c==0xfff5f8fd||c==0xfff4f8fd||c==0xfff5f9ff||c==0xfff4f8ff)return depth<=2?LIGHT_PAGE:LIGHT_SOFT;
        if(c==0xfff8fbff||c==0xfff2f8ff||c==0xfff3f7ff||c==0xffeaf4ff)return LIGHT_SOFT;
        return c;
    }
    static int lightText(int c,int bg) {
        if(alpha(c)<180||contrast(composite(c,bg),bg)>=4.5)return c;
        int spread=Math.max(r(c),Math.max(g(c),b(c)))-Math.min(r(c),Math.min(g(c),b(c)));
        if(spread<65)return contrast(0xff52647c,bg)>=4.5?0xff52647c:0xff123555;
        if(b(c)>r(c)*1.3&&b(c)>g(c)*1.1 && contrast(0xff0964d6,bg)>=4.5)return 0xff0964d6;
        // Make pale semantic labels readable on both neutral and tinted light panels.
        for(int step=1;step<=20;step++){
            int candidate=0xff000000|((r(c)*(20-step)/20)<<16)|((g(c)*(20-step)/20)<<8)|(b(c)*(20-step)/20);
            if(contrast(candidate,bg)>=4.5)return candidate;
        }
        return 0xff000000;
    }
    static boolean isBrandBlue(int color) {
        return alpha(color)>=180 && b(color)-r(color)>=48 && b(color)-g(color)>=14
                && luminance(color)<.56;
    }

    static int lightBlue(int color) {
        return isBrandBlue(color) ? darkenForPearl(color) : color;
    }

    static boolean lightInkSurface(int background) {
        return contrast(INK, background) >= 4.5;
    }

    static boolean goldAmount(boolean dark, int background) {
        return dark && contrast(AMOUNT_GOLD_HIGHLIGHT,background)>=4.5;
    }

    static int goldStop(int color,int background) {
        if(contrast(color,background)>=4.5)return color;
        int highlight=AMOUNT_GOLD_HIGHLIGHT;
        for(int part=1;part<=8;part++){
            int lifted=composite((color&0xffffff)|((255-part*31)<<24),highlight);
            if(contrast(lifted,background)>=4.5)return lifted;
        }
        return highlight;
    }

    static int amountInk(int background) {
        if(isBrandBlue(background) && contrast(PEARL,background)>=4.5)return PEARL;
        return lightInkSurface(background) ? INK : readableNeutral(background);
    }

    static int foreground(int original,int background,boolean dark) {
        if(alpha(original)==0)return original;
        if(isBrandBlue(background) && contrast(PEARL,background)>=4.5)return PEARL;
        int color=dark || !lightInkSurface(background) ? text(original,background) : lightText(original,background);
        if(contrast(composite(color,background),background)>=4.5)return color;
        return lightInkSurface(background)?INK:readableNeutral(background);
    }

    static int actionForeground(int original,int background,boolean dark) {
        if(alpha(original)==0)return original;
        if(!dark && lightInkSurface(background) && !isBrandBlue(background))return INK;
        return foreground(original,background,dark);
    }

    private static int readableNeutral(int background) {
        if(contrast(PEARL,background)>=4.5)return PEARL;
        return contrast(0xffffffff,background)>=contrast(0xff000000,background)?0xffffffff:0xff000000;
    }
    static int brand(int c) {
        if(!isBrandBlue(c) && (alpha(c)<180 || b(c)<g(c)*1.05 || g(c)<r(c)*1.3))return c;
        return darkenForPearl(c);
    }
    private static int darkenForPearl(int c) {
        int next=c;
        for(int i=0;i<16 && contrast(PEARL,next)<4.5;i++)
            next=0xff000000|((int)(r(next)*.92)<<16)|((int)(g(next)*.92)<<8)|(int)(b(next)*.92);
        return next;
    }
    static double luminance(int c) {
        return .2126*linear(r(c)/255d)+.7152*linear(g(c)/255d)+.0722*linear(b(c)/255d);
    }
    private static double linear(double x){return x<=.04045?x/12.92:Math.pow((x+.055)/1.055,2.4);}
    static double contrast(int a,int b){double x=luminance(a),y=luminance(b);return(Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
    static int text(int original,int bg) {
        if(alpha(original)==0)return original;
        int shown=composite(original,bg);
        if(contrast(shown,bg)>=4.5)return original;
        // Keep semantic colors recognizable, but brighten them against dark panels.
        int candidate;
        if(r(original)>b(original)*1.3 && g(original)>b(original)*1.1)candidate=0xffffdfa1;
        else if(r(original)>g(original)*1.25 && r(original)>b(original)*1.15)candidate=0xffffa9b4;
        else if(g(original)>r(original)*1.15 && g(original)>b(original)*1.08)candidate=0xff8ee5bc;
        else if(b(original)>r(original)*1.3 && b(original)>g(original)*1.1)candidate=ACCENT;
        else candidate=luminance(original)>.16?MUTED:TEXT;
        if(contrast(candidate,bg)>=4.5)return candidate;
        if(contrast(0xff102139,bg)>=4.5)return 0xff102139;
        return contrast(0xffffffff,bg)>=contrast(0xff000000,bg)?0xffffffff:0xff000000;
    }
}
