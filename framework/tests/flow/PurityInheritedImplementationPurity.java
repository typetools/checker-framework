// A class can implement an interface method by inheriting a method from its superclass. A call
// through the interface method can run the inherited method, so the class is an error if the
// inherited method is less pure than the interface method.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityInheritedImplementationPurity {
  static int count;

  @FunctionalInterface
  interface Plain {
    int get();
  }

  @FunctionalInterface
  interface Safe {
    @SideEffectFree
    int get();
  }

  /** Every implementation of Plain.get in a Both also implements Safe.get. */
  interface Both extends Plain, Safe {}

  static class Base {
    public int get() {
      return count++;
    }
  }

  static class SafeBase {
    @SideEffectFree
    public int get() {
      return 0;
    }
  }

  // A call through Safe.get can run Base.get, which has a side effect.
  // :: error: [purity.inherited]
  static class Impl extends Base implements Both {}

  static class SafeImpl extends SafeBase implements Both {}

  // Plain.get imposes nothing.
  static class PlainImpl extends Base implements Plain {}

  // :: error: [purity.inherited]
  static class SafeOnly extends Base implements Safe {}

  // The error is reported only where the inherited method first implements Safe.get.
  static class SubOfSafeOnly extends SafeOnly implements Both {}

  interface SafeSub extends Safe {
    @Override
    @SideEffectFree
    int get();
  }

  // A call through SafeSub.get or through Safe.get can run Base.get.  There is one error, which
  // checker/jtreg/puritylambda/PurityErrorCount.java checks.
  // :: error: [purity.inherited]
  static class SafeSubImpl extends Base implements SafeSub {}

  @SideEffectFree
  static int callPlain(Plain p) {
    return p.get();
  }

  /**
   * Every implementation of Plain.get in a Both is side-effect-free, because it also implements
   * Safe.get; an Impl, whose implementation is not, is reported at its declaration.
   */
  static int passesBoth(Both b) {
    return callPlain(b);
  }

  static int passesPlain(Plain p) {
    // :: error: [purity.functional.argument]
    return callPlain(p);
  }

  interface PureToString {
    @Override
    @Pure
    String toString();
  }

  // Object.toString is @SideEffectFree but not @Deterministic.
  // :: error: [purity.inherited]
  static class InheritsObjectToString implements PureToString {}

  static class OverridesToString implements PureToString {
    @Override
    @Pure
    public String toString() {
      return "";
    }
  }

  static class PureToStringBase {
    @Override
    @Pure
    public String toString() {
      return "";
    }
  }

  // The implementation of toString is PureToStringBase.toString, not Object.toString.
  static class InheritsPureToString extends PureToStringBase implements PureToString {}

  abstract static class AbstractToStringBase {
    @Override
    public abstract String toString();
  }

  // The class inherits no implementation of toString.
  abstract static class InheritsAbstractToString extends AbstractToStringBase
      implements PureToString {}

  interface SideEffectFreeObjectMethods {
    @Override
    @SideEffectFree
    String toString();

    @Override
    @Pure
    int hashCode();

    @Override
    @Pure
    boolean equals(Object other);
  }

  // Each method of Object is as pure as the interface method that it implements.
  static class InheritsObjectMethods implements SideEffectFreeObjectMethods {}
}
