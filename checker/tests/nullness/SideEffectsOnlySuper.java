// Tests of `@SideEffectsOnly` and `super`:
//  * A `@SideEffectsOnly("this")` method that is called via `super` side-effects the object that
//    the caller denotes as `this`, so the call discards the refinement of each of that object's
//    fields.
//  * A call that side-effects `this` discards the refinement of a stored expression written with
//    `super`, such as `super.f`.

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

    @SideEffectsOnly("this")
    void clearAll() {
      super.f = null;
      super.get().content = null;
    }

    // `this.f` denotes `HidingSub.f`, not `Super2.f`.
    @SideEffectsOnly("this.f")
    void clearF() {
      f = null;
    }

    // A call that side-effects `this` discards the refinement of an expression written with
    // `super`, such as `super.f`.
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

    // A call that side-effects only `HidingSub.f` keeps the refinement of `super.f`, which
    // denotes `Super2.f`.
    void superFSurvivesClearF() {
      super.f = new Object();
      clearF();
      super.f.toString();
    }
  }
}
