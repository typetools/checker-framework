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

  interface HasContent {
    @Pure
    Box contentBox();
  }

  interface HasMoreContent extends HasContent {
    @Override
    @Pure
    Box contentBox();
  }

  interface ReturnsHasContent {
    @Pure
    HasContent get();

    @SideEffectsOnly("this.get().contentBox()")
    void modify();
  }

  interface ReturnsHasMoreContent {
    @Pure
    HasMoreContent get();

    @SideEffectsOnly("this.get().contentBox()")
    void modify();
  }

  // On a `ReturnsBoth`, `this.get()` returns a `HasMoreContent`, so `this.get().contentBox()`
  // denotes the same object in both inherited annotations, even though it names
  // `HasContent.contentBox` in one and `HasMoreContent.contentBox` in the other.
  abstract static class ReturnsBoth implements ReturnsHasContent, ReturnsHasMoreContent {
    @Override
    public void modify() {
      get().contentBox().content = null;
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
    }
  }

  interface Inner1 {
    @Pure
    Object inner();
  }

  interface Inner2 {
    @Pure
    Box inner();
  }

  interface Inner12 extends Inner1, Inner2 {}

  interface GenericI<X extends Inner2> {
    @Pure
    X box();
  }

  interface GenericC<X extends Inner2> extends GenericI<X> {
    @Override
    @Pure
    X box();
  }

  @SideEffectsOnly("#1.box().inner()")
  static void clearInner(GenericI<Inner12> c) {
    c.box().inner().content = null;
  }

  @SideEffectsOnly("#1.box().inner()")
  static void callsClearInner(GenericC<Inner12> c) {
    clearInner(c);
  }

  // The type of `c.box()` is `Inner12`, the type argument in the bound of `T`, rather than
  // `Inner2`, the bound of `GenericC`'s type parameter.  The method that represents `inner()`
  // depends on that type.
  @SideEffectsOnly("#1.box().inner()")
  static <T extends GenericC<Inner12>> void callsClearInnerTypeVariable(T c) {
    clearInner(c);
  }

  // The same, where both declarations of `inner()` have the same return type, and where an abstract
  // class rather than an interface overrides `GenericI.box`.

  interface AnInner {
    @Pure
    Box inner();
  }

  interface NarrowInner extends AnInner, Inner2 {}

  abstract static class AbstractGenericC<X extends Inner2> implements GenericI<X> {
    @Override
    @Pure
    public abstract X box();
  }

  @SideEffectsOnly("#1.box().inner()")
  static void clearNarrowInner(GenericI<NarrowInner> g) {
    g.box().inner().content = null;
  }

  @SideEffectsOnly("#1.box().inner()")
  static void callsClearNarrowInner(AbstractGenericC<NarrowInner> c) {
    clearNarrowInner(c);
  }

  // The type of `c.box()` is `NarrowInner`, from the bound of `T`, not `X extends Inner2`, from
  // the declaration of `AbstractGenericC`.
  @SideEffectsOnly("#1.box().inner()")
  static <T extends AbstractGenericC<NarrowInner>> void callsClearNarrowInnerOnTypeVariable(T c) {
    clearNarrowInner(c);
  }

  // The bound of `T` is an intersection type, only one of whose components declares `box()`.
  @SideEffectsOnly("#1.box()")
  static <T extends Object & I> void clearsBoxOfIntersectionBound(T i) {
    i.box().content = null;
  }
}
