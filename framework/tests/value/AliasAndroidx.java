import androidx.annotation.IntRange;

// androidx.annotation.IntRange is a declaration annotation.  This test writes it on each kind of
// declaration whose type it constrains:  a field, a formal parameter, a method, and a local
// variable.
public class AliasAndroidx {

  @IntRange(from = 0, to = 255) int alpha;

  public void localVariables() {
    @IntRange(from = 0, to = 10) int i = 10;
    // :: error: [assignment]
    @IntRange(from = 0, to = 10) int j = 13;
    // :: error: [assignment]
    @IntRange(from = 0) int k = -1;
  }

  public void field() {
    alpha = 255;
    // :: error: [assignment]
    alpha = 256;
  }

  public void setAlpha(@IntRange(from = 0, to = 255) int a) {
    alpha = a;
  }

  public void callSetAlpha() {
    setAlpha(0);
    // :: error: [argument]
    setAlpha(-1);
  }

  public @IntRange(from = 0, to = 255) int getAlpha() {
    return alpha;
  }

  public @IntRange(from = 1, to = 12) int month() {
    // :: error: [return]
    return 13;
  }

  public void useReturnValue() {
    @IntRange(from = 0, to = 255) int a = getAlpha();
    // :: error: [assignment]
    @IntRange(from = 0, to = 100) int b = getAlpha();
  }
}
