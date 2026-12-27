import org.checkerframework.common.value.qual.*;

public class TypeCast {

  public void charIntDoubleTest() {
    int a = 98;
    long b = 98;
    double c = 98.0;
    float d = 98.0f;
    char e = 'b';
    short f = 98;
    byte g = 98;

    @IntVal({'b'}) char h = (char) a;
    h = (char) b;
    h = (char) c;
    h = (char) d;
    h = (char) f;
    h = (char) g;

    @IntVal({98}) int i = (int) b;
    i = (int) c;
    i = (int) d;
    i = (int) e;
    i = (int) f;
    i = (int) g;

    @DoubleVal({98.0}) double j = (double) a;
    j = (double) b;
    j = (double) d;
    j = (double) e;
    j = (double) f;
    j = (double) g;
  }

  void otherCast() {

    byte[] b = (byte[]) null;
    @BoolVal(true) boolean bool = (boolean) true;
  }
}
