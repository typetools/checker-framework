// A `@KeyFor` type that names a local variable says nothing about a different local variable that
// has the same name.

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

public class KeyForReusedVariableName {

  // In the first block, `k` becomes a key for the first `m`, and `x` is initialized to `k`.
  Runnable variableWithInitializer(Map<String, Object> a, Map<String, Object> b, String k) {
    {
      final Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return () -> {};
      }
    }
    final String x = k;
    final Map<String, Object> m = b;
    // :: error: [dereference.of.nullable]
    return () -> m.get(x).toString();
  }

  Runnable blankFinalVariable(Map<String, Object> a, Map<String, Object> b, String k) {
    {
      final Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return () -> {};
      }
    }
    final String x = k;
    final Map<String, Object> m;
    m = b;
    // :: error: [dereference.of.nullable]
    return () -> m.get(x).toString();
  }

  Runnable effectivelyFinalVariable(Map<String, Object> a, Map<String, Object> b, String k) {
    {
      Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return () -> {};
      }
    }
    String x = k;
    Map<String, Object> m;
    m = b;
    // :: error: [dereference.of.nullable]
    return () -> m.get(x).toString();
  }

  // The second `m` is declared before `x` is, but is assigned after `x` is.
  Runnable blankFinalVariableAssignedLater(Map<String, Object> a, Map<String, Object> b, String k) {
    {
      final Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return () -> {};
      }
    }
    final Map<String, Object> m;
    final String x = k;
    m = b;
    // :: error: [dereference.of.nullable]
    return () -> m.get(x).toString();
  }

  Function<Map<String, Object>, String> lambdaParameter(Map<String, Object> a, String k) {
    {
      final Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return z -> "";
      }
    }
    // :: error: [dereference.of.nullable]
    return (Map<String, Object> m) -> m.get(k).toString();
  }

  Function<Map<String, Object>, String> lambdaParameterAndInitialValue(
      Map<String, Object> a, String k) {
    {
      final Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return z -> "";
      }
    }
    final String x = k;
    // :: error: [dereference.of.nullable]
    return (Map<String, Object> m) -> m.get(x).toString();
  }

  // A parameter or local variable of a method of a local class can shadow a local variable of the
  // enclosing method.

  void shadowingParameter(Map<String, Object> m, String k) {
    if (!m.containsKey(k)) {
      return;
    }
    class L {
      String go(Map<String, Object> m) {
        // :: error: [dereference.of.nullable]
        return m.get(k).toString();
      }
    }
  }

  void shadowingParameterAndInitialValue(Map<String, Object> m, String k) {
    if (!m.containsKey(k)) {
      return;
    }
    final String x = k;
    class L {
      String go(Map<String, Object> m) {
        // :: error: [dereference.of.nullable]
        return m.get(x).toString();
      }

      Runnable goLambda(Map<String, Object> m) {
        // :: error: [dereference.of.nullable]
        return () -> m.get(x).toString();
      }
    }
  }

  void shadowingLocalVariable(Map<String, Object> m, Map<String, Object> b, String k) {
    if (!m.containsKey(k)) {
      return;
    }
    final String x = k;
    class L {
      Runnable withInitializer() {
        final Map<String, Object> m = b;
        // :: error: [dereference.of.nullable]
        return () -> m.get(x).toString();
      }

      Runnable blankFinal() {
        final Map<String, Object> m;
        m = b;
        // :: error: [dereference.of.nullable]
        return () -> m.get(x).toString();
      }
    }
  }

  // A pattern variable is declared without an assignment.

  void patternVariable(Map<String, Object> a, Object b, String k) {
    {
      final Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return;
      }
    }
    if (b instanceof HashMap<?, ?> m) {
      // :: error: [dereference.of.nullable]
      m.get(k).toString();
    }
  }

  Runnable capturedPatternVariable(Map<String, Object> a, Object b, String k) {
    {
      final Map<String, Object> m = a;
      if (!m.containsKey(k)) {
        return () -> {};
      }
    }
    final String x = k;
    if (b instanceof HashMap<?, ?> m) {
      // :: error: [dereference.of.nullable]
      return () -> m.get(x).toString();
    }
    return () -> {};
  }

  // In the rest of this file, the fact is about the variable that is used, even though a different
  // variable has the same name.

  void unrelatedVariables(Map<String, Object> a, Map<String, Object> b, String k) {
    {
      final Map<String, Object> m = a;
      if (m.containsKey(k)) {
        final String x = k;
        Runnable r = () -> m.get(x).toString();
      }
    }
    {
      final Map<String, Object> m = b;
      if (m.containsKey(k)) {
        final String x = k;
        Runnable r = () -> m.get(x).toString();
      }
    }
  }

  void unrelatedMembersOfLocalClass(Map<String, Object> m, String k) {
    if (!m.containsKey(k)) {
      return;
    }
    final String x = k;
    Runnable anonymous =
        new Runnable() {
          @Override
          public void run() {
            final Map<String, Object> m = new HashMap<>();
          }
        };
    class L {
      void before(Map<String, Object> m) {}

      void go() {
        m.get(x).toString();
        Runnable r = () -> m.get(x).toString();
      }

      void after(Map<String, Object> m) {}
    }
  }

  Runnable capturedPatternVariableIsKey(Object b, String k) {
    if (b instanceof HashMap<?, ?> m && m.containsKey(k)) {
      final String x = k;
      return () -> m.get(x);
    }
    return () -> {};
  }

  // `x` is declared before `m`, but is assigned after `m` is.
  Runnable blankFinalKey(Map<String, Object> a, String k) {
    final String x;
    final Map<String, Object> m = a;
    if (m.containsKey(k)) {
      x = k;
      class L {
        Runnable go() {
          m.get(x).toString();
          return () -> m.get(x).toString();
        }
      }
      return () -> m.get(x).toString();
    }
    return () -> {};
  }
}
