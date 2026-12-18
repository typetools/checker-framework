// Tests of `@SideEffectsOnly` and `super`:
//  * A `@SideEffectsOnly("this")` method that is called via `super` side-effects the object that
//    the caller denotes as `this`, so the call discards the refinement of each of that object's
//    fields.
//  * A call that side-effects `this` discards the refinement of a stored expression written with
//    `super`, such as `super.f`.
//  * `super` in a callee's `@SideEffectsOnly` annotation denotes the callee's receiver, not the
//    caller's `this`.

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

  // The fields `f` are Strings, which cannot be the object that holds them.  If they were Objects,
  // then a call that side-effects `s.f` might modify the object that it holds, which might be any
  // object, including `this`.
  static class Super2 {
    @Nullable String f;
    Box box = new Box();

    @Pure
    Box get() {
      return box;
    }
  }

  static class HidingSub extends Super2 {
    // Hides `Super2.f`.
    @Nullable String f;

    Box otherBox = new Box();

    @Override
    @Pure
    Box get() {
      return otherBox;
    }

    @SideEffectsOnly("super.f")
    void clearSuperF() {
      super.f = null;
    }

    // `super.get()` is `box`.
    @SideEffectsOnly("super.get()")
    void clearSuperGet() {
      super.get().content = null;
    }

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
      super.f = "";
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
      super.f = "";
      clearF();
      super.f.toString();
    }

    // `s` might be `this`, so the call might side-effect the caller's `Super2.f`.
    void clearsPossiblyThisSuperF(HidingSub s) {
      super.f = "";
      s.clearSuperF();
      // :: error: (dereference.of.nullable)
      super.f.toString();
    }

    // `t` might be `this`, so a call that side-effects the caller's `Super2.f` might side-effect
    // `t`'s.
    void clearsSuperFOfPossiblyThis(Super2 t) {
      t.f = "";
      clearSuperF();
      // :: error: (dereference.of.nullable)
      t.f.toString();
    }

    // `s` might be `this`, but the call side-effects `Super2.f`, not `HidingSub.f`.
    void hidingFSurvivesClearsPossiblyThisSuperF(HidingSub s) {
      f = "";
      s.clearSuperF();
      f.toString();
    }
  }

  static class NonHidingSub extends Super2 {
    @SideEffectsOnly("super.f")
    void clearSuperF() {
      super.f = null;
    }

    // `s` might be `this`, so the call might side-effect the caller's `f`.
    void clearsPossiblyThisF(NonHidingSub s) {
      f = "";
      s.clearSuperF();
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  static class Caller extends Super2 {
    // The callee side-effects `s`'s `Super2.f`, not the caller's.
    void clearsOtherSuperF(HidingSub s) {
      f = "";
      s.clearSuperF();
      f.toString();
    }

    // The callee side-effects `s.box.content`.
    void clearsOtherSuperGet(HidingSub s) {
      s.box.content = new Object();
      s.clearSuperGet();
      // :: error: (dereference.of.nullable)
      s.box.content.toString();
    }
  }
}
