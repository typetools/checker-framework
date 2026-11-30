// A `@SideEffectsOnly("this")` method that is called via `super` side-effects the object that the
// caller denotes as `this`, so refinements of that object's fields must be discarded.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlySuper {

  static class Super {
    @Nullable Object f;

    @SideEffectsOnly("this")
    void clear() {
      f = null;
    }
  }

  static class Sub extends Super {
    void viaSuper() {
      f = new Object();
      super.clear();
      // :: error: (dereference.of.nullable)
      f.toString();
    }

    void viaThis() {
      f = new Object();
      this.clear();
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  static class Box {
    @Nullable Object content;
  }

  static class Super2 {
    @Nullable Object f;
    Box box = new Box();

    @Pure
    Box get() {
      return box;
    }
  }

  static class HidingSub extends Super2 {
    // Hides `Super2.f`.
    @Nullable Object f;

    Box otherBox = new Box();

    @Override
    @Pure
    Box get() {
      return otherBox;
    }

    @SideEffectsOnly("this")
    void clearAll() {
      super.f = null;
      super.get().content = null;
    }

    // A refinement of an expression written with `super`, such as `super.f`, is discarded by a
    // call that side-effects `this`.
    void refinesSuperF() {
      super.f = new Object();
      clearAll();
      // :: error: (dereference.of.nullable)
      super.f.toString();
    }

    void refinesSuperGet() {
      super.get().content = new Object();
      clearAll();
      // :: error: (dereference.of.nullable)
      super.get().content.toString();
    }
  }
}
