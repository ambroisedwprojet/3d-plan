package android.graphics;
public class Paint { public static final int ANTI_ALIAS_FLAG=1; public enum Cap { BUTT, ROUND } public Paint(){} public Paint(int f){} public void setColor(int c){} public int getColor(){return 0;} public void setStrokeWidth(float w){} public float getStrokeWidth(){return 0;} public void setStrokeCap(Cap c){} public Cap getStrokeCap(){return Cap.BUTT;} }
