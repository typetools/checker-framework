// Test that purity checking accounts for the implicit call to `close()` at the end of a
// try-with-resources statement.

import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityTryWithResources {

  static int count = 0;

  static class ImpureResource implements AutoCloseable {
    @SideEffectFree
    ImpureResource() {}

    @Override
    public void close() {
      count++;
    }
  }

  static class FreeResource implements AutoCloseable {
    @SideEffectFree
    FreeResource() {}

    @Override
    @SideEffectFree
    public void close() {}
  }

  /** Inherits {@code close()}, and thus its purity. */
  static class FreeSubResource extends FreeResource {
    @SideEffectFree
    FreeSubResource() {}
  }

  interface Plain {
    String get();
  }

  interface Free {
    @SideEffectFree
    Object get();
  }

  // Methods

  @SideEffectFree
  void impureVariable() {
    // :: error: [purity.call]
    try (ImpureResource r = new ImpureResource()) {}
  }

  @SideEffectFree
  void impureExpression(ImpureResource r) {
    // :: error: [purity.call]
    try (r) {}
  }

  @SideEffectFree
  <T extends ImpureResource> void impureTypeVariable(T r) {
    // :: error: [purity.call]
    try (r) {}
  }

  @SideEffectFree
  void secondResourceIsImpure(FreeResource r1, ImpureResource r2) {
    try (r1;
        // :: error: [purity.call]
        r2) {}
  }

  @SideEffectFree
  void free(FreeResource r1, FreeSubResource r2) {
    try (r1;
        r2;
        FreeResource r3 = new FreeResource()) {}
  }

  // If a resource's type inherits `close()` from unrelated interfaces, then the method that runs
  // overrides each declaration, so it is side-effect-free if any of the declarations is.

  interface PlainCloseable extends AutoCloseable {
    @Override
    void close();
  }

  interface OtherPlainCloseable extends AutoCloseable {
    @Override
    void close();
  }

  interface FreeCloseable extends AutoCloseable {
    @Override
    @SideEffectFree
    void close();
  }

  interface PlainAndFree extends PlainCloseable, FreeCloseable {}

  /** Overrides {@code FreeCloseable.close()}, and thus inherits its purity. */
  interface FreeSubCloseable extends FreeCloseable {
    @Override
    void close();
  }

  @SideEffectFree
  <T extends PlainCloseable & FreeCloseable> void plainAndFreeExpression(T r) {
    try (r) {}
  }

  @SideEffectFree
  <T extends PlainCloseable & FreeCloseable> void plainAndFreeVariable(T r) {
    try (T alias = r) {}
  }

  @SideEffectFree
  <T extends FreeCloseable & PlainCloseable> void freeAndPlainExpression(T r) {
    try (r) {}
  }

  @SideEffectFree
  <T extends FreeCloseable & PlainCloseable> void freeAndPlainVariable(T r) {
    try (T alias = r) {}
  }

  @SideEffectFree
  void inheritsPlainAndFree(PlainAndFree r) {
    try (r) {}
  }

  @SideEffectFree
  <T extends PlainCloseable & FreeSubCloseable> void plainAndFreeSub(T r) {
    try (r) {}
  }

  @SideEffectFree
  <T extends PlainCloseable & OtherPlainCloseable> void plainAndPlain(T r) {
    // :: error: [purity.call]
    try (r) {}
  }

  // A method of a class takes precedence over a method of an interface.
  @SideEffectFree
  <T extends ImpureResource & FreeCloseable> void impureClassAndFree(T r) {
    // :: error: [purity.call]
    try (r) {}
  }

  // The implicit call to `close()` affects determinism exactly as an explicit call does.  A
  // `close()` method that has a side effect might store a nondeterministic value.

  @Deterministic
  int deterministicImpure(ImpureResource r) {
    // :: error: [purity.call]
    try (r) {}
    // :: error: [purity.call]
    r.close();
    return 0;
  }

  @Pure
  int pureImpure(ImpureResource r) {
    // :: error: [purity.call]
    try (r) {}
    return 0;
  }

  // A side-effect-free method that returns no value is deterministic.
  @Deterministic
  int deterministicFree(FreeResource r) {
    try (r) {}
    r.close();
    return 0;
  }

  // Every caller was required to supply deterministic code.
  @Deterministic
  int deterministicFunctionalParameter(Closer r) {
    try (r) {}
    r.close();
    return 0;
  }

  void unannotated(ImpureResource r) {
    try (r) {}
  }

  // A functional-interface parameter holds code that every caller of a side-effect-free method was
  // required to check, so the implicit call to `close()` is permitted, as an explicit call is.

  @FunctionalInterface
  interface Closer extends AutoCloseable {
    @Override
    void close();
  }

  @SideEffectFree
  void functionalParameter(Closer r) {
    try (r) {}
    r.close();
  }

  void functionalParameterCallers() {
    functionalParameter(() -> {});
    // :: error: [purity.assign.field] :: error: [purity.functional.argument]
    functionalParameter(() -> count++);
  }

  @SideEffectFree
  void functionalLocalVariable(Closer r) {
    // Only the parameter itself is known to hold the value that the caller supplied.
    // :: error: [purity.call]
    try (Closer r2 = r) {}
  }

  Closer closerField = () -> {};

  @SideEffectFree
  void functionalField() {
    final Closer local = closerField;
    // :: error: [purity.call]
    try (local) {}
  }

  // The enclosing method makes no promise about its parameter.
  void functionalParameterOfUnannotated(Closer r) {
    Free f =
        () -> {
          // :: error: [purity.call]
          try (r) {}
          return "";
        };
  }

  // Lambdas

  void lambdas(ImpureResource impure, FreeResource free) {
    Free f1 =
        () -> {
          // :: error: [purity.call]
          try (impure) {}
          return "";
        };
    Free f2 =
        () -> {
          try (free) {}
          return "";
        };
    Free f3 =
        (Plain & Free)
            () -> {
              // :: error: [purity.call]
              try (impure) {}
              return "";
            };
    Free f4 =
        (Plain & Free)
            () -> {
              try (free) {}
              return "";
            };
    Plain p =
        () -> {
          try (impure) {}
          return "";
        };
  }
}
