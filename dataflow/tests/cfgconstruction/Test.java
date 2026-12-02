import java.io.IOException;

public class Test {

  public void manyNestedTryFinallyBlocks() {
    try {
      System.out.println("!");
    } finally {
      try {
        System.out.println("!");
      } finally {
        try {
          System.out.println("!");
        } finally {
          try {
            System.out.println("!");
          } finally {
            try {
              System.out.println("!");
            } finally {
              System.out.println("!");
            }
          }
        }
      }
    }
  }

  public Runnable lambdaAndClassInFinallyBlock(boolean b) {
    try {
      if (b) {
        return null;
      }
      System.out.println("!");
    } finally {
      Runnable r = () -> System.out.println("!");
      class Local {}
      r.run();
    }
    return null;
  }

  void mightThrow() throws IOException {}

  // The finally block that assigns `finished` has three exceptional copies, one for each of
  // IOException, RuntimeException, and Error, because each of them is rethrown to a different
  // catch block.
  public void finallyCopyForEachCatchBlock() {
    boolean finished = false;
    try {
      try {
        try {
          try {
            mightThrow();
          } finally {
            finished = true;
          }
        } catch (IOException e) {
        }
      } catch (RuntimeException e) {
      }
    } catch (Error e) {
    }
  }

  static class CloseException1 extends Exception {}

  static class CloseException2 extends Exception {}

  interface CloseThrows1 extends AutoCloseable {
    @Override
    void close() throws CloseException1;
  }

  interface CloseThrows2 extends AutoCloseable {
    @Override
    void close() throws CloseException2;
  }

  interface CloseThrowsBoth extends CloseThrows1, CloseThrows2 {}

  // The resource's type inherits two abstract close() methods, so the implicit close() call can
  // throw only the checked exceptions that both of them can throw:  none.
  public void closeInheritedFromTwoInterfaces(CloseThrowsBoth resource) {
    try (CloseThrowsBoth r = resource) {}
  }

  interface GenericResource<E extends Exception> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  // As a member of GenericResource<RuntimeException>, close() throws no checked exception.
  public void closeOfParameterizedType(GenericResource<RuntimeException> resource) {
    try (GenericResource<RuntimeException> r = resource) {}
  }
}
