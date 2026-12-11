// An inherited method implements an interface method only with the type arguments that a subclass
// gives its superclass.  The superclass already has the interface as a supertype, but the
// inherited method does not implement the interface method there, so the subclass is checked.

import java.util.function.IntSupplier;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityInheritedImplementationSpecialization {

  interface Weak {
    int run(IntSupplier f, String tag);
  }

  interface PureWeak {
    @SideEffectFree
    int run(IntSupplier f, String tag);
  }

  static class Base<T> {
    @SideEffectFree
    public int run(IntSupplier f, T tag) {
      return f.getAsInt();
    }
  }

  /** Base<T>.run does not implement Weak.run here, so there is nothing to check. */
  abstract static class Mid<T> extends Base<T> implements Weak {}

  /** Base.run implements Weak.run only in Sub, and a call through Weak.run checks nothing of f. */
  // :: error: [purity.inherited.functional.parameter]
  static class Sub extends Mid<String> {}

  /** The error is reported only where the inherited method first implements Weak.run. */
  static class SubOfSub extends Sub {}

  static class Impure<T> {
    public int run(IntSupplier f, T tag) {
      return 0;
    }
  }

  abstract static class ImpureMid<T> extends Impure<T> implements PureWeak {}

  /** Impure.run implements PureWeak.run only in ImpureSub, and it is not side-effect-free. */
  // :: error: [purity.inherited]
  static class ImpureSub extends ImpureMid<String> {}

  /** The type argument that specializes Base.run is that of an enclosing type. */
  static class Outer<T> {
    /** Base<T>.run does not implement Weak.run here, so there is nothing to check. */
    abstract class InnerMid extends Base<T> implements Weak {}
  }

  /** Base.run implements Weak.run only in InnerSub, and a call through Weak.run checks nothing. */
  // :: error: [purity.inherited.functional.parameter]
  static final class InnerSub extends Outer<String>.InnerMid {
    InnerSub(Outer<String> outer) {
      outer.super();
    }
  }
}
