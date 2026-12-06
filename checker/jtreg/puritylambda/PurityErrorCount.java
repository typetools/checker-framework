import java.util.function.Function;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;

/**
 * Tests the number of purity errors at a single line, and the declaration that each one names. The
 * flow tests' expected diagnostics cannot tell one error from two errors with the same key on the
 * same line.
 */
public class PurityErrorCount {

  interface SefFunc {
    @SideEffectFree
    String doNothing();
  }

  interface PureFunc {
    @Pure
    String doNothing();
  }

  interface DetFunc {
    @Deterministic
    String doNothing();
  }

  /** Inherits {@code SefFunc.doNothing} and {@code PureFunc.doNothing}, which differ in purity. */
  interface SefAndPureFunc extends SefFunc, PureFunc {}

  /** Inherits {@code SefFunc.doNothing} and {@code DetFunc.doNothing}, which differ in purity. */
  interface SefAndDetFunc extends SefFunc, DetFunc {}

  static String myMethod() {
    return "";
  }

  void methodReferences() {
    // One error, for PureFunc.doNothing, which requires everything that SefFunc.doNothing does.
    SefAndPureFunc f1 = PurityErrorCount::myMethod;
    // Two errors, one for each declaration.
    SefAndDetFunc f2 = PurityErrorCount::myMethod;
  }

  /** Inherits {@code PureFunction.apply}, whose declaring type has type arguments. */
  interface StringLength extends PureFunction<String, Integer> {}

  static Integer unannotatedLength(String s) {
    return s.length();
  }

  void methodReferenceToGenericSupertypeMethod() {
    // One error, for PureFunction.apply.  It names `PureFunction<String, Integer>`, the type that
    // declares the method, with the type arguments that `StringLength` supplies.
    StringLength f3 = PurityErrorCount::unannotatedLength;
  }

  interface PureFunction<T, R> extends Function<T, R> {
    @Override
    @SideEffectFree
    R apply(T t);
  }

  @SideEffectFree
  static int callee(Function<String, Integer> f, String s) {
    return 0;
  }

  int count = 0;

  void lambdaArgument(String s) {
    // `PureFunction.apply` requires everything that `callee` requires, so the checker reports the
    // body's field assignment (`purity.assign.field`) once, naming `PureFunction.apply`.  The
    // checker also reports that the argument is less pure than `callee` requires
    // (`purity.functional.argument`).
    callee((PureFunction<String, Integer>) t -> count++, s);
  }

  @Pure
  static int pureCallee(Function<String, Integer> f, String s) {
    return 0;
  }

  void lambdaArgumentToPureCallee(String s) {
    // `pureCallee` requires determinism, which `PureFunction.apply` does not.  The body's field
    // assignment violates both side-effect-freedom and determinism, and the checker reports it
    // once, naming `PureFunction.apply`.  The checker also reports that the argument is less pure
    // than `pureCallee` requires (`purity.functional.argument`).
    pureCallee((PureFunction<String, Integer>) t -> count++, s);
  }

  @Deterministic
  static int deterministicLength(String t) {
    return t.length();
  }

  void sideEffectingCallInArgumentToPureCallee(String s) {
    // The call is deterministic but not side-effect-free.  Only `PureFunction.apply` requires
    // side-effect-freedom, so the checker reports the call (`purity.call`) once, naming
    // `PureFunction.apply`.
    pureCallee((PureFunction<String, Integer>) t -> deterministicLength(t), s);
  }
}
