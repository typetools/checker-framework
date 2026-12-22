// An annotation in a static context must not call an instance method on an implicit receiver.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.*;
import org.checkerframework.dataflow.qual.Pure;

public class InstanceMethodInStaticContext {

  @Pure
  @Nullable Object instanceMethod() {
    return null;
  }

  @Pure
  static @Nullable Object staticMethod() {
    return null;
  }

  @Pure
  Map<String, String> instanceMap() {
    return new HashMap<>();
  }

  @EnsuresNonNull("instanceMethod()")
  // :: error: [flowexpr.parse.error.contract]
  static void ensuresInstance() {}

  @RequiresNonNull("instanceMethod()")
  // :: error: [flowexpr.parse.error.contract]
  static void requiresInstance() {}

  @RequiresNonNull("staticMethod()")
  static void requiresStatic() {
    staticMethod().toString();
  }

  @RequiresNonNull("instanceMethod()")
  void requiresInstanceFromInstance() {
    instanceMethod().toString();
  }

  @RequiresNonNull("#1.instanceMethod()")
  static void requiresExplicitReceiver(InstanceMethodInStaticContext other) {
    other.instanceMethod().toString();
  }

  // :: error: [expression.unparsable]
  static void dependentParameterType(@KeyFor("instanceMap()") String key) {}

  void dependentParameterTypeFromInstance(@KeyFor("instanceMap()") String key) {}

  // :: error: [expression.unparsable]
  static @Nullable @KeyFor("instanceMap()") String staticField;

  static void localVariable() {
    // :: error: [expression.unparsable]
    @KeyFor("instanceMap()") String key;
  }

  interface StringConsumer {
    void accept(String s);
  }

  // :: error: [expression.unparsable]
  // :: error: [lambda.param]
  static StringConsumer lambdaParameter =
      (@KeyFor("instanceMap()") String key) -> {};
}
