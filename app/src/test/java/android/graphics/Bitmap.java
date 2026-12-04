package android.graphics;
public class Bitmap {
  public enum Config { ARGB_8888 }
  public enum CompressFormat { PNG, JPEG }
  int w, h; int[] px;
  public static Bitmap createBitmap(int w, int h, Config c) { Bitmap b = new Bitmap(); b.w=w; b.h=h; b.px=new int[w*h]; return b; }
  public static Bitmap createBitmap(int[] p, int w, int h, Config c) { Bitmap b = createBitmap(w,h,c); System.arraycopy(p,0,b.px,0,w*h); return b; }
  public static Bitmap createBitmap(Bitmap s, int x, int y, int w, int h) { return createBitmap(w,h,Config.ARGB_8888); }
  public static Bitmap createScaledBitmap(Bitmap s, int w, int h, boolean f) { return createBitmap(w,h,Config.ARGB_8888); }
  public Bitmap copy(Config c, boolean m) { return createBitmap(px, w, h, c); }
  public void eraseColor(int c) { java.util.Arrays.fill(px, c); }
  public void getPixels(int[] out, int off, int stride, int x, int y, int w, int h) { System.arraycopy(px,0,out,0,w*h); }
  public int getPixel(int x, int y) { return px[y*w+x]; }
  public int getWidth() { return w; } public int getHeight() { return h; }
  public void recycle() {}
  public boolean compress(CompressFormat f, int q, java.io.OutputStream o) { return true; }
}
