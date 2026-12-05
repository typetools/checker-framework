// `super` and `this` denote the same object, so an expression written with either as the receiver
// is covered by `@SideEffectsOnly("this")`.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SuperSeonly {

  static class Super {
    Object f;
    int g;

    @SideEffectsOnly("this")
    void modifiesThis() {
      f = null;
    }
  }

  static class Sub extends Super {

    // Calling a `@SideEffectsOnly("this")` method through `super` side-effects the object that the
    // caller denotes as `this`.
    @SideEffectsOnly("this")
    void callsSuperMethod() {
      super.modifiesThis();
    }

    @SideEffectsOnly("this")
    void assignsThroughSuper() {
      super.f = null;
      super.g++;
    }

    @SideEffectsOnly("#1")
    void thisIsNotListed(Object unused) {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.modifiesThis();
      // :: error: (purity.incorrect.sideeffectsonly)
      super.f = null;
    }
  }

  static class HidingSub extends Super {
    // Hides `Super.f`.
    Object f;

    // `super.f` in the annotation and in the body both denote `Super.f`.
    @SideEffectsOnly("super.f")
    void assignsSuperField() {
      super.f = null;
    }

    @SideEffectsOnly("super.f")
    void assignsOwnField() {
      // :: error: (purity.incorrect.sideeffectsonly)
      f = null;
    }
  }

  static class Box {
    Object content;
  }

  static class Super2 {
    Box box = new Box();

    @Pure
    Box get() {
      return box;
    }

    @Pure
    final Box getFinal() {
      return box;
    }

    @SideEffectsOnly("this.get()")
    void clearGet() {
      get().content = null;
    }
  }

  // `super.get()` invokes `Super2.get()` directly, whereas `this.get()` dispatches on the run-time
  // class of the receiver, which might be a subclass of `Sub2` that overrides `get()`.  So the two
  // calls can return different objects.
  static class Sub2 extends Super2 {
    @SideEffectsOnly("this.get()")
    void assignsThroughSuperGet() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.get().content = null;
    }

    @SideEffectsOnly("super.get()")
    void assignsThroughThisGet() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.get().content = null;
    }

    @SideEffectsOnly("super.get()")
    void assignsThroughSuperGetListed() {
      super.get().content = null;
    }

    // `getFinal()` cannot be overridden, so `super.getFinal()` and `this.getFinal()` are the same.
    @SideEffectsOnly("this.getFinal()")
    void assignsThroughSuperGetFinal() {
      super.getFinal().content = null;
    }

    // `super.get()` returns an object that is reached through `this`.
    @SideEffectsOnly("this")
    void assignsThroughSuperGetToThis() {
      super.get().content = null;
    }

    // Within `clearGet()`, `get()` dispatches on the run-time class of the receiver, just as the
    // caller's `this.get()` does.
    @SideEffectsOnly("this.get()")
    void callsSuperClearGet() {
      super.clearGet();
    }

    @SideEffectsOnly("super.get()")
    void callsSuperClearGetListedAsSuper() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.clearGet();
    }
  }

  static class Super3 {
    Box box = new Box();

    @Pure
    private Box getPrivate() {
      return box;
    }

    @SideEffectsOnly("getPrivate()")
    void clearGetPrivate() {
      getPrivate().content = null;
    }
  }

  // `getPrivate()` cannot be overridden, so `super.getPrivate()` and the callee's
  // `getPrivate()` are the same.
  static class Sub3 extends Super3 {
    @SideEffectsOnly("super.getPrivate()")
    void callsSuperClearGetPrivate() {
      super.clearGetPrivate();
    }
  }
}
