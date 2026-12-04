// `super.m()` invokes the superclass's `m` directly, whereas `this.m()` dispatches on the run-time
// class of the receiver, which might override `m`.  So the two calls can return different objects,
// and a refinement of an expression that contains one of them does not apply to the corresponding
// expression that contains the other, unless no class overrides `m`.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

public class SuperCallNotThisCall {

  static class Box {
    @Nullable Object content;
  }

  static class Super {
    Box box1 = new Box();

    @Pure
    Box get() {
      return box1;
    }

    @Pure
    final Box getFinal() {
      return box1;
    }
  }

  static class Sub extends Super {
    void superRefinementDoesNotApplyToThis() {
      super.get().content = new Object();
      // :: error: (dereference.of.nullable)
      this.get().content.toString();
    }

    void thisRefinementDoesNotApplyToSuper() {
      this.get().content = new Object();
      // :: error: (dereference.of.nullable)
      super.get().content.toString();
    }

    void superRefinementAppliesToSuper() {
      super.get().content = new Object();
      super.get().content.toString();
    }

    // `getFinal()` cannot be overridden, so `super.getFinal()` and `this.getFinal()` are the same.
    void finalMethodRefinementAppliesToThis() {
      super.getFinal().content = new Object();
      this.getFinal().content.toString();
    }
  }

  // At run time, `this` in `Sub`'s methods can be a `SubSub`, whose `get()` returns a different
  // object than `Super.get()` does.
  static class SubSub extends Sub {
    Box box2 = new Box();

    @Override
    @Pure
    Box get() {
      return box2;
    }
  }
}
