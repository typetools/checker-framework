// An overriding method must not side-effect more than the overridden method's
// `@SideEffectsOnly` annotation permits.  Otherwise a call whose receiver is statically of the
// supertype would retain a refinement that the override invalidates.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.framework.qual.EnsuresQualifier;

public class SideEffectsOnlyOverride {

  // `inner` is an Inner, which cannot be a Cell, and `Inner.g` is a String, which cannot refer to a
  // Cell.  If `inner` were a Cell, or if `Inner.g` were an Object (which might be a Cell), then a
  // call that side-effects `c.inner` might modify `c`, and so might change `c.g`.  (The analysis
  // does not account for objects that are reached through `c.inner`, such as through a field of a
  // subclass of Inner; see `CFAbstractStore.mayChangeValue`.)
  static class Cell {
    @Tainted Object g;
    @Tainted Inner inner;
  }

  static class Inner {
    @Tainted String g;
  }

  static class Super {
    @SideEffectsOnly("#1.inner")
    void m(Cell c) {}
  }

  /** Side-effects exactly what the supertype permits. */
  static class SubSame extends Super {
    @SideEffectsOnly("#1.inner")
    @Override
    void m(Cell c) {}
  }

  /** Side-effects less than the supertype permits: `#1.inner.g` is reached through `#1.inner`. */
  static class SubDeeper extends Super {
    @SideEffectsOnly("#1.inner.g")
    @Override
    void m(Cell c) {}
  }

  /** Side-effects nothing at all. */
  static class SubSideEffectFree extends Super {
    @SideEffectFree
    @Override
    void m(Cell c) {}
  }

  /** Side-effects more than the supertype permits. */
  static class SubMore extends Super {
    @SideEffectsOnly({"#1.inner", "#1.g"})
    @Override
    // :: error: purity.sideeffectsonly.overriding
    void m(Cell c) {}
  }

  /** `#1` is not reached through `#1.inner`, so side-effecting it is more than permitted. */
  static class SubWhole extends Super {
    @SideEffectsOnly("#1")
    @Override
    // :: error: purity.sideeffectsonly.overriding
    void m(Cell c) {}
  }

  interface I {
    @SideEffectsOnly("#1.g")
    void m(Cell c);
  }

  /**
   * A method that overrides methods in two supertypes inherits the union of what they permit, which
   * is more than either one of them permits -- even though the method writes no annotation of its
   * own. One error is issued for each supertype.
   */
  static class SubOfTwo extends Super implements I {
    @Override
    // :: error: purity.sideeffectsonly.overriding :: error: purity.sideeffectsonly.overriding
    public void m(Cell c) {}
  }

  /** A supertype without `@SideEffectsOnly` constrains nothing. */
  static class Unconstrained {
    void m(Cell c) {}
  }

  static class SubOfUnconstrained extends Unconstrained {
    @SideEffectsOnly("#1.inner")
    @Override
    void m(Cell c) {}
  }

  @EnsuresQualifier(expression = "#1.g", qualifier = Untainted.class)
  // :: error: contracts.postcondition
  static void makeUntainted(Cell c) {}

  /**
   * Without the override check, this refinement would be wrongly retained: the call resolves
   * statically to {@code Super.m}, which does not permit side-effecting {@code c.g}, but it may
   * execute {@code SubMore.m}, which does.
   */
  static void testDynamicDispatch(Super s, Cell c) {
    makeUntainted(c);
    s.m(c);
    @Untainted Object y = c.g;
  }
}
