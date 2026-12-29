// An expression that contains a cast of `null` must not appear in an inferred annotation, because
// the Checker Framework cannot parse some casts, such as `(List<?>) null`, in an annotation.  A
// cast
// such as `(Object[]) a` parses the annotation that was inferred for its operand, and it should not
// issue an "expression.unparsable" error.

import java.util.List;
import org.checkerframework.dataflow.qual.Pure;

public class SameLenCastNull {

  @Pure
  static String[] arrays(Object o) {
    return new String[0];
  }

  @Pure
  static String string(Object o) {
    return "";
  }

  void assignment() {
    String[] a = arrays((Object) null);
    Object[] b = (Object[]) a;
  }

  void nestedCall() {
    String[] a = arrays(arrays((Object) null));
    Object[] b = (Object[]) a;
  }

  void parameterizedCast() {
    String[] a = arrays((List<?>) null);
    Object[] b = (Object[]) a;
  }

  void newArray() {
    int[] a = new int[arrays((Object) null).length];
    Object b = (Object) a;
  }

  void startsWith(String s) {
    if (string((Object) null).startsWith(s)) {
      long len = (long) s.length();
    }
  }
}
