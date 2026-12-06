/*
 * @test
 * @summary Do not issue unique.leaked for a use of a variable whose type is not written in source
 * code.  JDK 22+ javac attaches the annotations in InferredTypesAliasingBase.class to types read
 * from that class file, including types that javac infers from them.  On JDK 21 and earlier,
 * javac does not attach them, so this test passes even without the fix.
 *
 * @compile -XDrawDiagnostics -processor org.checkerframework.common.aliasing.AliasingChecker InferredTypesAliasingBase.java
 * @compile/fail/ref=InferredTypesAliasing.goal -XDrawDiagnostics -processor org.checkerframework.common.aliasing.AliasingChecker InferredTypesAliasing.java
 */

import org.checkerframework.common.aliasing.qual.Unique;

public class InferredTypesAliasing {
  static Object sink;

  static void take(Object o) {}

  void varLocal() {
    var sb = InferredTypesAliasingBase.create();
    sink = sb;
  }

  void varLocalParenthesized() {
    var sb = InferredTypesAliasingBase.create();
    sink = (sb);
  }

  void varLocalInArray() {
    var sb = InferredTypesAliasingBase.create();
    Object[] array = {sb};
  }

  void varLocalChainedAssignment() {
    var sb = InferredTypesAliasingBase.create();
    sink = sb = InferredTypesAliasingBase.create();
  }

  void varLocalInSwitch(int i) {
    var sb = InferredTypesAliasingBase.create();
    sink =
        switch (i) {
          default -> sb;
        };
  }

  void varLocalInConditional(boolean b) {
    var sb = InferredTypesAliasingBase.create();
    sink = b ? sb : sb;
  }

  void varLocalInConditionalArgument(boolean b) {
    var sb = InferredTypesAliasingBase.create();
    take(b ? sb : sb);
  }

  void varLocalInConditionalInArray(boolean b) {
    var sb = InferredTypesAliasingBase.create();
    Object[] array = {b ? sb : sb};
  }

  void varLocalInSwitchArgument(int i) {
    var sb = InferredTypesAliasingBase.create();
    take(
        switch (i) {
          default -> sb;
        });
  }

  // The annotations written in source code are still used.

  void explicitLocal() {
    @Unique StringBuilder sb = InferredTypesAliasingBase.create();
    sink = sb;
  }

  void explicitLocalInSwitch(int i) {
    @Unique StringBuilder sb = InferredTypesAliasingBase.create();
    sink =
        switch (i) {
          default -> sb;
        };
  }

  void explicitLocalInConditional(boolean b) {
    @Unique StringBuilder sb = InferredTypesAliasingBase.create();
    sink = b ? sb : sb;
  }

  void explicitLocalInConditionalArgument(boolean b) {
    @Unique StringBuilder sb = InferredTypesAliasingBase.create();
    take(b ? sb : sb);
  }

  void explicitLocalInConditionalInArray(boolean b) {
    @Unique StringBuilder sb = InferredTypesAliasingBase.create();
    Object[] array = {b ? sb : sb};
  }

  void explicitLocalInSwitchArgument(int i) {
    @Unique StringBuilder sb = InferredTypesAliasingBase.create();
    take(
        switch (i) {
          default -> sb;
        });
  }

  // The type of a lambda parameter comes from the functional interface method, whose annotations
  // are written in source code, even if the lambda does not write the parameter's type.

  interface UniqueConsumer {
    void accept(@Unique Object x);
  }

  void implicitLambdaParameter() {
    UniqueConsumer c =
        x -> {
          sink = x;
        };
  }

  void explicitLambdaParameter() {
    UniqueConsumer c =
        (@Unique Object x) -> {
          sink = x;
        };
  }
}
