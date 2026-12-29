// An inherited method implements an interface method only with the type arguments that a subclass
// gives its superclass, or only as a member of a raw superclass.  The superclass already has the
// interface as a supertype, but the inherited method does not implement the interface method there,
// so the subclass is checked.

import java.util.function.IntSupplier;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityInheritedImplementationSpecialization {

  interface PureWeak {
    @SideEffectFree
    int run(IntSupplier f, String tag);
  }

  static class Impure<T> {
    public int run(IntSupplier f, T tag) {
      return 0;
    }
  }

  abstract static class ImpureMid<T> extends Impure<T> implements PureWeak {}

  /** Impure.run implements PureWeak.run only in ImpureSub, and it is not side-effect-free. */
  // :: error: [purity.inherited]
  static class ImpureSub extends ImpureMid<String> {}

  interface PureObjectWeak {
    @SideEffectFree
    int run(Object tag);
  }

  static class Writer<T> {
    int count;

    public int run(T tag) {
      return count++;
    }
  }

  /** Writer<T>.run does not implement PureObjectWeak.run here, so there is nothing to check. */
  abstract static class WriterMid<T> extends Writer<T> implements PureObjectWeak {}

  /**
   * As a member of the raw type WriterMid, Writer.run is erased to run(Object), so it implements
   * PureObjectWeak.run only in RawSub, and it is not side-effect-free.
   */
  // :: error: [purity.inherited]
  static final class RawSub extends WriterMid {}

  /** The type argument that specializes Impure.run is that of an enclosing type. */
  static class Outer<T> {
    /** Impure<T>.run does not implement PureWeak.run here, so there is nothing to check. */
    abstract class InnerMid extends Impure<T> implements PureWeak {}
  }

  /** Impure.run implements PureWeak.run only in InnerSub, and it is not side-effect-free. */
  // :: error: [purity.inherited]
  static final class InnerSub extends Outer<String>.InnerMid {
    InnerSub(Outer<String> outer) {
      outer.super();
    }
  }
}
