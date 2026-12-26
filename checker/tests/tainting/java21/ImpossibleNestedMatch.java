// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// javac checks a nested record pattern against the type of the record component in the Java type
// of the enclosing record pattern.  The inferred type of the enclosing record pattern can have a
// more specific component type, which no value of the nested record pattern's type can have.

import java.util.ArrayList;
import java.util.function.Supplier;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class ImpossibleNestedMatch {

  record Outer<T>(T value) implements Supplier<T> {
    public T get() {
      return value;
    }
  }

  record Inner<U>(U value) {}

  // No ArrayList is an Inner.
  void unrelatedClass(Supplier<ArrayList<String>> s) {
    if (s instanceof Outer<?>(Inner(var x))) {}
  }

  record NonGenericInner(String value) {
    public String value(@Untainted NonGenericInner this) {
      return value;
    }
  }

  // No ArrayList is a NonGenericInner, so its accessor is never invoked.
  void unrelatedNonGenericClass(Supplier<@Tainted ArrayList<String>> s) {
    if (s instanceof Outer<?>(NonGenericInner(var x))) {}
  }

  record GenericInner<U>(U value) {
    public U value(@Untainted GenericInner<U> this) {
      return value;
    }
  }

  // No String is a GenericInner, so its accessor is never invoked.
  void unrelatedNonParameterizedType(Supplier<@Tainted String> s) {
    if (s instanceof Outer<?>(GenericInner(var x))) {}
  }

  record IntegerSupplier<E>(E e) implements Supplier<Integer> {
    public Integer get() {
      throw new Error();
    }
  }

  // No Supplier<String> is a Supplier<Integer>.
  void conflictingTypeArgument(Supplier<Supplier<String>> s) {
    if (s instanceof Outer<?>(IntegerSupplier(var x))) {}
  }
}
