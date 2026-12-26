// A @Unique constructor leaks "this" through an argument of a constructor call or through an
// array initializer.

import org.checkerframework.common.aliasing.qual.*;

public class UniqueConstructorThisLeakNewAndArray {
  static Object sink;

  static class Holder {
    Holder(Object o) {}

    Holder(@NonLeaked Object o, int i) {}

    Holder(@LeakedToResult Object o, long l) {}

    Holder(int i, Object... values) {}
  }

  public @Unique UniqueConstructorThisLeakNewAndArray(boolean b) {
    // :: error: [unique.leaked]
    sink = new Holder(this);
    // :: error: [unique.leaked]
    sink = new Holder(b ? this : null);
    // :: error: [unique.leaked]
    sink = new Holder((Object) this);
    // :: error: [unique.leaked]
    sink = new Holder(0, null, this);
    // :: error: [unique.leaked]
    sink = new Holder(this) {};
  }

  public @Unique UniqueConstructorThisLeakNewAndArray(int i) {
    new Holder(this, 0);
    sink = new Holder(this, 0);
    new Holder(this, 0L);
    // :: error: [unique.leaked]
    sink = new Holder(this, 0L);
  }

  public @Unique UniqueConstructorThisLeakNewAndArray(long l) {
    // :: error: [unique.leaked]
    sink = new Object[] {this};
    // :: error: [unique.leaked]
    sink = new Object[] {null, (this)};
    // :: error: [unique.leaked]
    Object[] array = {this};
    sink = array;
  }

  // Not a @Unique constructor, so no leak.
  public UniqueConstructorThisLeakNewAndArray(String s) {
    sink = new Holder(this);
    sink = new Object[] {this};
  }

  class Inner {
    public @Unique Inner() {
      // The enclosing instance is not the object under construction.
      sink = new Holder(UniqueConstructorThisLeakNewAndArray.this);
      sink = new Object[] {UniqueConstructorThisLeakNewAndArray.this};
    }

    public @Unique Inner(boolean b) {
      // :: error: [unique.leaked]
      sink = new Holder(Inner.this);
      // :: error: [unique.leaked]
      sink = new Object[] {Inner.this};
    }
  }
}
