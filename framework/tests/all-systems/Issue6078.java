import java.lang.invoke.MethodHandle;

public class Issue6078 {
  @SuppressWarnings("nullness:argument") // true positive.
  static void call(MethodHandle methodHandle, Object[] array) throws Throwable {
    // `invoke` is signature polymorphic:  javac uses the argument types as the parameter types.
    methodHandle.invoke();
    methodHandle.invoke(1L);
    methodHandle.invoke("");
    methodHandle.invoke(array);
    methodHandle.invoke(null);
  }

  void use() {
    foo();
  }

  @SafeVarargs
  private final <T> void foo(T... ts) {}
}
