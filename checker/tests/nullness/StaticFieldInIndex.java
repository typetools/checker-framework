import org.checkerframework.checker.nullness.qual.Nullable;

// A write to a static field through one class name changes the field that an array index reads
// through another class name, even if the two classes are unrelated, as `Left` and `Right` are.
public class StaticFieldInIndex {

  static class Base {
    static int f;
  }

  static final class Left extends Base {}

  static final class Right extends Base {}

  static class Holder {
    @Nullable Object x;
  }

  static void fieldOfElement(Holder[] arr) {
    if (arr[Right.f].x != null) {
      Left.f = 1;
      // :: error: [dereference.of.nullable]
      arr[Right.f].x.toString();
    }
  }

  static void element(@Nullable Object[] arr) {
    if (arr[Right.f] != null) {
      Left.f = 1;
      // :: error: [dereference.of.nullable]
      arr[Right.f].toString();
    }
  }
}
