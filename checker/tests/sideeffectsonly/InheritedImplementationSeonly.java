// A class can implement an interface method by inheriting a method from its superclass.  The
// inherited method must not side-effect more than the interface method's `@SideEffectsOnly`
// annotation permits, because a call through the interface method can run the inherited method.

import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class InheritedImplementationSeonly {

  static class Cell {
    Object f;
    Object g;
  }

  interface I {
    @SideEffectsOnly("#1.f")
    void m(Cell c);
  }

  /** Inherits the annotation of I.m. */
  interface SubI extends I {
    @Override
    void m(Cell c);
  }

  interface Whole {
    @SideEffectsOnly("#1")
    void m(Cell c);
  }

  interface Safe extends I {
    @Override
    @SideEffectFree
    void m(Cell c);
  }

  interface Unconstrained {
    void m(Cell c);
  }

  static class Unannotated {
    public void m(Cell c) {
      c.g = "";
    }
  }

  static class WritesF {
    @SideEffectsOnly("#1.f")
    public void m(Cell renamed) {
      renamed.f = "";
    }
  }

  static class WritesG {
    @SideEffectsOnly("#1.g")
    public void m(Cell c) {
      c.g = "";
    }
  }

  static class WritesNothing {
    @SideEffectFree
    public void m(Cell c) {}
  }

  // :: error: (purity.sideeffectsonly.inherited)
  static class UnannotatedImpl extends Unannotated implements I {}

  // :: error: (purity.sideeffectsonly.inherited)
  static class UnannotatedSubImpl extends Unannotated implements SubI {}

  // :: error: (purity.sideeffectsonly.inherited)
  static class WritesGImpl extends WritesG implements I {}

  static class WritesFImpl extends WritesF implements I {}

  static class WritesNothingImpl extends WritesNothing implements I {}

  static class UnconstrainedImpl extends Unannotated implements Unconstrained {}

  /** `#1.g` is reached through `#1`. */
  static class WholeImpl extends WritesG implements Whole {}

  /** The error is reported only where the inherited method first implements I.m. */
  static class SubOfWritesGImpl extends WritesGImpl implements I {}

  /** The purity.inherited error subsumes the violation of I.m's annotation. */
  // :: error: (purity.inherited)
  static class SafeImpl extends WritesG implements Safe {}

  static class ThisBase {
    Object field;

    @SideEffectsOnly("this.field")
    public void n() {
      field = "";
    }
  }

  interface WritesThis {
    @SideEffectsOnly("this")
    void n();
  }

  static class ThisImpl extends ThisBase implements WritesThis {}
}
