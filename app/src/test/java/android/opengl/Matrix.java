package android.opengl;
public class Matrix {
  public static void setIdentityM(float[] m, int o) { for (int i = 0; i < 16; i++) m[o + i] = (i % 5 == 0) ? 1f : 0f; }
  public static void translateM(float[] m, int o, float x, float y, float z) { for (int i = 0; i < 4; i++) m[o + 12 + i] += m[o + i] * x + m[o + 4 + i] * y + m[o + 8 + i] * z; }
  public static void scaleM(float[] m, int o, float x, float y, float z) { for (int i = 0; i < 4; i++) { m[o + i] *= x; m[o + 4 + i] *= y; m[o + 8 + i] *= z; } }
  public static void multiplyMM(float[] r, int ro, float[] a, int ao, float[] b, int bo) {
    float[] t = new float[16];
    for (int c = 0; c < 4; c++) for (int w = 0; w < 4; w++) { float s = 0; for (int k = 0; k < 4; k++) s += a[ao + k * 4 + w] * b[bo + c * 4 + k]; t[c * 4 + w] = s; }
    System.arraycopy(t, 0, r, ro, 16);
  }
  public static void rotateM(float[] m, int o, float a, float x, float y, float z) {
    double r = Math.toRadians(a); float c = (float) Math.cos(r), s = (float) Math.sin(r);
    float l = (float) Math.sqrt(x * x + y * y + z * z); x /= l; y /= l; z /= l;
    float[] R = new float[16];
    R[0] = x * x * (1 - c) + c; R[4] = x * y * (1 - c) - z * s; R[8] = x * z * (1 - c) + y * s;
    R[1] = y * x * (1 - c) + z * s; R[5] = y * y * (1 - c) + c; R[9] = y * z * (1 - c) - x * s;
    R[2] = x * z * (1 - c) - y * s; R[6] = y * z * (1 - c) + x * s; R[10] = z * z * (1 - c) + c; R[15] = 1;
    multiplyMM(m, o, m, o, R, 0);
  }

  public static void multiplyMV(float[] r, int ro, float[] m, int mo, float[] v, int vo) {
    float[] t = new float[4];
    for (int i = 0; i < 4; i++) { float s = 0; for (int k = 0; k < 4; k++) s += m[mo + k * 4 + i] * v[vo + k]; t[i] = s; }
    System.arraycopy(t, 0, r, ro, 4);
  }
  public static boolean invertM(float[] inv, int io, float[] m, int mo) {
    double[] a = new double[16]; for (int i = 0; i < 16; i++) a[i] = m[mo + i];
    double[] r = new double[16]; for (int i = 0; i < 16; i++) r[i] = (i % 5 == 0) ? 1 : 0;
    // Gauss-Jordan on column-major treated as row-major of transpose: invert directly in index form M[row][col] = a[col*4+row]
    double[][] A = new double[4][8];
    for (int row = 0; row < 4; row++) { for (int col = 0; col < 4; col++) A[row][col] = a[col * 4 + row]; A[row][4 + row] = 1; }
    for (int c = 0; c < 4; c++) {
      int piv = c; for (int k = c + 1; k < 4; k++) if (Math.abs(A[k][c]) > Math.abs(A[piv][c])) piv = k;
      if (Math.abs(A[piv][c]) < 1e-12) return false;
      double[] tmp = A[c]; A[c] = A[piv]; A[piv] = tmp;
      double d = A[c][c]; for (int k = 0; k < 8; k++) A[c][k] /= d;
      for (int rr = 0; rr < 4; rr++) if (rr != c) { double f = A[rr][c]; for (int k = 0; k < 8; k++) A[rr][k] -= f * A[c][k]; }
    }
    for (int row = 0; row < 4; row++) for (int col = 0; col < 4; col++) inv[io + col * 4 + row] = (float) A[row][4 + col];
    return true;
  }
  public static void setLookAtM(float[] rm, int o, float ex, float ey, float ez, float cx, float cy, float cz, float ux, float uy, float uz) {
    float fx = cx - ex, fy = cy - ey, fz = cz - ez;
    float rlf = 1.0f / (float) Math.sqrt(fx * fx + fy * fy + fz * fz); fx *= rlf; fy *= rlf; fz *= rlf;
    float sx = fy * uz - fz * uy, sy = fz * ux - fx * uz, sz = fx * uy - fy * ux;
    float rls = 1.0f / (float) Math.sqrt(sx * sx + sy * sy + sz * sz); sx *= rls; sy *= rls; sz *= rls;
    float vx = sy * fz - sz * fy, vy = sz * fx - sx * fz, vz = sx * fy - sy * fx;
    rm[o] = sx; rm[o + 1] = vx; rm[o + 2] = -fx; rm[o + 3] = 0;
    rm[o + 4] = sy; rm[o + 5] = vy; rm[o + 6] = -fy; rm[o + 7] = 0;
    rm[o + 8] = sz; rm[o + 9] = vz; rm[o + 10] = -fz; rm[o + 11] = 0;
    rm[o + 12] = 0; rm[o + 13] = 0; rm[o + 14] = 0; rm[o + 15] = 1;
    translateM(rm, o, -ex, -ey, -ez);
  }
  public static void perspectiveM(float[] m, int o, float fovy, float aspect, float zNear, float zFar) {
    float f = 1.0f / (float) Math.tan(fovy * (Math.PI / 360.0));
    float rangeReciprocal = 1.0f / (zNear - zFar);
    for (int i = 0; i < 16; i++) m[o + i] = 0;
    m[o] = f / aspect; m[o + 5] = f; m[o + 10] = (zFar + zNear) * rangeReciprocal; m[o + 11] = -1.0f; m[o + 14] = 2.0f * zFar * zNear * rangeReciprocal;
  }
}
