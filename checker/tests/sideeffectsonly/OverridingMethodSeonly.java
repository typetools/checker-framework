// A callee's `@SideEffectsOnly("this.box()")` names the callee's `box`, and a caller's names the
// caller's `box`, which might override it.  On the same receiver, the two calls dispatch to the
// same implementation, so they denote the same object.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class OverridingMethodSeonly {

  static class Box {
    Object content;
  }

  interface I {
    @Pure
    Box box();

    @SideEffectsOnly("this.box()")
    default void clear() {
      box().content = null;
    }
  }

  static class C implements I {
    Box b = new Box();
    Box other = new Box();

    @Override
    @Pure
    public Box box() {
      return b;
    }

    @SideEffectsOnly("this.box()")
    void callsThisClear() {
      this.clear();
    }

    @SideEffectsOnly("this.box()")
    void callsImplicitClear() {
      clear();
    }

    @SideEffectsOnly("this.other")
    void callsThisClearOtherListed() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.clear();
    }

    // `c.box()` is not `this.box()`:  `c` might be a different object.
    @SideEffectsOnly("this.box()")
    void callsClearOnParameter(C c) {
      // :: error: (purity.incorrect.sideeffectsonly)
      c.clear();
    }

    @SideEffectsOnly("#1.box()")
    void callsClearOnParameterListed(C c) {
      c.clear();
    }
  }

  static class S {
    Box sBox = new Box();

    @Pure
    Box box() {
      return sBox;
    }

    @SideEffectsOnly("this.box()")
    void clear() {
      box().content = null;
    }
  }

  static class D extends S {
    Box b = new Box();

    @Override
    @Pure
    Box box() {
      return b;
    }

    // `super.clear()` invokes `S.clear` directly, but within it, `box()` dispatches on the run-time
    // class of the receiver, just as the caller's `this.box()` does.
    @SideEffectsOnly("this.box()")
    void callsSuperClear() {
      super.clear();
    }

    @SideEffectsOnly("this.box()")
    void callsThisClear() {
      this.clear();
    }
  }

  interface J {
    @Pure
    Box box();

    @SideEffectsOnly("this.box()")
    default void clearJ() {
      box().content = null;
    }
  }

  // `CIJ.box` overrides both `I.box` and `J.box`, which are unrelated to one another.
  static class CIJ implements I, J {
    Box b = new Box();

    @Override
    @Pure
    public Box box() {
      return b;
    }

    @SideEffectsOnly("this.box()")
    void callsClear() {
      clear();
    }

    @SideEffectsOnly("this.box()")
    void callsClearJ() {
      clearJ();
    }
  }

  static class A {
    Box aBox = new Box();

    @Pure
    public Box box() {
      return aBox;
    }
  }

  // `CAJ` does not declare `box()`.  The `box()` that it inherits from `A` implements `J.box`, so
  // on a `CAJ`, a call of `J.box` runs `A.box`.
  static class CAJ extends A implements J {
    @SideEffectsOnly("this.box()")
    void callsClearJ() {
      clearJ();
    }
  }

  // `AbsIJ` inherits both `I.box` and `J.box`, and no `box()` implements them.  Every subclass's
  // implementation overrides both, so on an `AbsIJ`, a call of either runs the same method.
  abstract static class AbsIJ implements I, J {
    @SideEffectsOnly("this.box()")
    void callsClear() {
      clear();
    }

    @SideEffectsOnly("this.box()")
    void callsClearJ() {
      clearJ();
    }
  }

  interface NotPureBox {
    Box box();

    @SideEffectsOnly("this.box()")
    // :: error: (purity.impure.sideeffectsonly)
    void clear();
  }

  // `NotPureBox.box` is not side-effect-free, so the checker does not treat a call of it as
  // reached through its receiver, as it treats a call of the side-effect-free `PureBox.box`.  The
  // checker does not equate the two calls, even though on a `PureBox`, both run `PureBox.box`.
  abstract static class PureBox implements NotPureBox {
    Box b = new Box();

    @Override
    @Pure
    public Box box() {
      return b;
    }

    @SideEffectsOnly("this.box()")
    void callsClear() {
      // :: error: (purity.incorrect.sideeffectsonly)
      clear();
    }
  }

  interface K {
    @Pure
    Box box();

    @SideEffectsOnly("this.box()")
    void clearK();
  }

  // The overriding method's `this.box()` names `CK.box`, and the overridden method's names
  // `K.box`.  On a `CK`, both calls run `CK.box`.
  static class CK implements K {
    Box b = new Box();

    @Override
    @Pure
    public Box box() {
      return b;
    }

    @Override
    @SideEffectsOnly("this.box()")
    public void clearK() {
      box().content = null;
    }
  }

  static class CKOther implements K {
    Box b = new Box();
    Box other = new Box();

    @Override
    @Pure
    public Box box() {
      return b;
    }

    @Override
    @SideEffectsOnly("this.other")
    // :: error: (purity.sideeffectsonly.overriding)
    public void clearK() {
      other.content = null;
    }
  }

  static class GBox {
    Object content;

    @Pure
    GBox get() {
      return this;
    }
  }

  static class SubGBox extends GBox {
    GBox inner = new GBox();

    @Override
    @Pure
    GBox get() {
      return inner;
    }
  }

  interface CovI {
    @Pure
    GBox gbox();

    @SideEffectsOnly("this.gbox().get()")
    default void clearGet() {
      gbox().get().content = null;
    }
  }

  // `CovC.gbox` has a covariant return type.  In the caller's annotation, `this.gbox().get()` names
  // `SubGBox.get`; in the callee's, it names `GBox.get`.  On a `CovC`, both run `SubGBox.get`.
  static class CovC implements CovI {
    SubGBox b = new SubGBox();

    @Override
    @Pure
    public SubGBox gbox() {
      return b;
    }

    @SideEffectsOnly("this.gbox().get()")
    void callsClearGet() {
      clearGet();
    }
  }

  // `Inner` is nested in `Outer` and extends it.  Within `Inner`, `Outer.this` is the enclosing
  // instance, which is not `this`, so `Outer.this.box()` is not `this.box()`.
  static class Outer {
    Box outerBox = new Box();

    @Pure
    Box box() {
      return outerBox;
    }

    @SideEffectsOnly("this.box()")
    void clear() {
      box().content = null;
    }

    class Inner extends Outer {
      Box b = new Box();

      @Override
      @Pure
      Box box() {
        return b;
      }

      @SideEffectsOnly("this.box()")
      void clearsOuterBox() {
        // :: error: (purity.incorrect.sideeffectsonly)
        Outer.this.box().content = null;
      }

      @SideEffectsOnly("Outer.this.box()")
      void clearsOuterBoxListed() {
        Outer.this.box().content = null;
      }

      @SideEffectsOnly("this.box()")
      void clearsThisBox() {
        this.box().content = null;
      }

      // The implicit receiver of `clear()`, which `Inner` inherits from `Outer`, is `this`, not
      // `Outer.this`.
      @SideEffectsOnly("this.box()")
      void callsInheritedClear() {
        clear();
      }

      @SideEffectsOnly("this.box()")
      void callsInheritedClearExplicitly() {
        this.clear();
      }
    }

    // In the annotation of `Outer.clear`, `this` is `this`, not an enclosing instance, so the
    // annotation of the overriding method may name the same expression.
    class InnerOverride extends Outer {
      Box b = new Box();

      @Override
      @Pure
      Box box() {
        return b;
      }

      @Override
      @SideEffectsOnly("this.box()")
      void clear() {
        box().content = null;
      }
    }
  }
}
