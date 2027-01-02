// A method that overrides methods in two supertypes obeys both of their `@SideEffectsOnly`
// annotations, so it inherits what both permit, not just the first supertype's annotation.  The
// `value` element of `@SideEffectsOnly` is significant, unlike that of the other inherited
// declaration annotations.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.framework.qual.EnsuresQualifier;

public class SideEffectsOnlyInherit {

  static class Cell {
    @Tainted Object f;
    @Tainted Object g;
  }

  interface I {
    @SideEffectsOnly("#1.f")
    void m(Cell c);
  }

  static class Base {
    @SideEffectsOnly("#1.g")
    public void m(Cell c) {}
  }

  // `C.m` obeys the contracts of both `I.m` and `Base.m`, so it side-effects neither `#1.f` nor
  // `#1.g`.  Whichever supertype `AnnotatedTypes.overriddenMethods` yields first, the result is the
  // same.
  static class C extends Base implements I {
    @Override
    public void m(Cell c) {}
  }

  interface FAndG {
    @SideEffectsOnly({"#1.f", "#1.g"})
    void m(Cell c);
  }

  // Both supertypes permit `E.m` to side-effect `#1.g`, and only `#1.g`.
  static class E extends Base implements FAndG {
    @Override
    public void m(Cell c) {}
  }

  interface Whole {
    @SideEffectsOnly("#1")
    void m(Cell c);
  }

  // `#1.g` is reached through `#1`, so both supertypes permit `W.m` to side-effect `#1.g`.
  static class W extends Base implements Whole {
    @Override
    public void m(Cell c) {}
  }

  @EnsuresQualifier(expression = "#1.f", qualifier = Untainted.class)
  @SideEffectFree
  // :: error: contracts.postcondition
  static void makeFUntainted(Cell c) {}

  @EnsuresQualifier(expression = "#1.g", qualifier = Untainted.class)
  @SideEffectFree
  // :: error: contracts.postcondition
  static void makeGUntainted(Cell c) {}

  static void testC(C receiver, Cell c) {
    makeFUntainted(c);
    makeGUntainted(c);
    receiver.m(c);
    @Untainted Object x = c.f;
    @Untainted Object y = c.g;
  }

  static void testE(E receiver, Cell c) {
    makeFUntainted(c);
    makeGUntainted(c);
    receiver.m(c);
    @Untainted Object x = c.f;
    // :: error: assignment
    @Untainted Object y = c.g;
  }

  static void testW(W receiver, Cell c) {
    makeFUntainted(c);
    makeGUntainted(c);
    receiver.m(c);
    @Untainted Object x = c.f;
    // :: error: assignment
    @Untainted Object y = c.g;
  }

  // A `@SideEffectsOnly` written on the method itself is authoritative: nothing is inherited.
  @SuppressWarnings("purity.sideeffectsonly.overriding")
  static class D extends Base implements I {
    @SideEffectsOnly("#1.f")
    @Override
    public void m(Cell c) {}
  }

  static void testOwnAnnotationWins(D receiver, Cell c) {
    makeGUntainted(c);
    receiver.m(c);
    @Untainted Object y = c.g;
  }

  interface Container {
    @Pure
    Cell cell();
  }

  interface SubContainer extends Container {
    @Override
    @Pure
    Cell cell();
  }

  interface GenericParameter<T extends Container> {
    @SideEffectsOnly("#1.cell()")
    void m(T container);
  }

  interface NonGenericParameter {
    @SideEffectsOnly("#1.cell()")
    void m(SubContainer container);
  }

  // `#1.cell()` names `Container.cell` in one inherited annotation and `SubContainer.cell` in the
  // other.  In `SpecializesParameter.m`, `#1` is a `SubContainer`, so the two calls denote the same
  // object, and both supertypes permit side-effecting it.
  static class SpecializesParameter implements GenericParameter<SubContainer>, NonGenericParameter {
    @Override
    public void m(SubContainer container) {
      container.cell().f = null;
    }
  }

  // Determining what `Recursive.f` inherits requires the purity of `Recursive.f`, because the
  // annotation on `CallsRecursive.f` calls it.  This test checks that the checker terminates.
  interface CallsRecursive {
    @Deterministic
    @SideEffectsOnly("#1.f(#1)")
    // :: error: (purity.impure.sideeffectsonly)
    Object f(Recursive r);
  }

  interface PermitsParameter {
    @SideEffectsOnly("#1")
    Object f(Recursive r);
  }

  interface Recursive extends CallsRecursive, PermitsParameter {
    @Override
    Object f(Recursive r);
  }
}
