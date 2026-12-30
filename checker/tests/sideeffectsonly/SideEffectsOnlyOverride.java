// An overriding method must not side-effect more than the overridden method's
// `@SideEffectsOnly` annotation permits.  Otherwise a call whose receiver is statically of the
// supertype would retain a refinement that the override invalidates.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.framework.qual.EnsuresQualifier;

public class SideEffectsOnlyOverride {

  static class Cell {
    @Tainted Object g;
    @Tainted Cell inner;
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

  static class MapHolder {
    Map<Cell, Cell> map = new HashMap<>();

    @SideEffectsOnly("this")
    void clearThis(Cell key) {}

    @SideEffectsOnly({"this", "#1"})
    void clearThisAndKey(Cell key) {}
  }

  static class MapHolderSub extends MapHolder {
    /**
     * {@code Map.get} is side-effect-free, so {@code this.map.get(#1)} might return {@code #1} or
     * an object that {@code #1} reaches, which {@code this} does not reach.
     */
    @SideEffectsOnly("this.map.get(#1)")
    @Override
    // :: error: purity.sideeffectsonly.overriding
    void clearThis(Cell key) {}

    /**
     * {@code this} reaches the receiver of {@code this.map.get(#1)}, and {@code #1} its argument.
     */
    @SideEffectsOnly("this.map.get(#1)")
    @Override
    void clearThisAndKey(Cell key) {}
  }

  static class Globals {
    static Cell cell = new Cell();

    @Pure
    static Cell getCell() {
      return cell;
    }
  }

  static class ThisOnly {
    @SideEffectsOnly("this")
    void m() {}
  }

  static class ThisOnlySub extends ThisOnly {
    /**
     * {@code Globals.getCell()} has no argument, so it might return a static field, which {@code
     * this} does not reach.
     */
    @SideEffectsOnly("Globals.getCell()")
    @Override
    // :: error: purity.sideeffectsonly.overriding
    void m() {}
  }
}
