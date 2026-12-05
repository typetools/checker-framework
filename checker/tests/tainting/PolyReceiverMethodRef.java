import org.checkerframework.checker.tainting.qual.*;

// The polymorphic receiver of a method that a bound or super method reference refers to takes its
// qualifier from the expression before "::", not from the receiver of the functional interface
// method.
public class PolyReceiverMethodRef {

  static class Box {
    @PolyTainted Object get(@PolyTainted Box this) {
      throw new Error();
    }
  }

  interface UntaintedSupplier {
    @Untainted Object get();
  }

  interface UntaintedReceiverSupplier {
    @Untainted Object get(@Untainted UntaintedReceiverSupplier this);
  }

  void bound(@Tainted Box tainted, @Untainted Box untainted) {
    UntaintedSupplier s1 = untainted::get;
    // :: error: [methodref.return]
    UntaintedSupplier s2 = tainted::get;
    @Untainted UntaintedReceiverSupplier s3 = untainted::get;
    // :: error: [methodref.return]
    @Untainted UntaintedReceiverSupplier s4 = tainted::get;
  }

  static class SubBox extends Box {
    void untaintedSuper(@Untainted SubBox this) {
      UntaintedSupplier s = super::get;
    }

    void taintedSuper(@Tainted SubBox this) {
      // :: error: [methodref.return]
      UntaintedSupplier s = super::get;
    }
  }
}
