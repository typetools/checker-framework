// Test case for type argument inference of a generic method call whose receiver's type is not a
// declared type, when the call is an argument of another generic method call.

public class GenericCallReceiverBound {

  static class HasGeneric {
    <S> S generic(S s) {
      return s;
    }
  }

  interface HasGenericInterface {
    <S> S generic(S s);
  }

  interface Marker {}

  static class GenericException extends Exception {
    <S> S generic(S s) {
      return s;
    }
  }

  static class ExceptionA extends GenericException {}

  static class ExceptionB extends GenericException {}

  static <T> void consume(T t) {}

  // The upper bound of the receiver's type is itself a type variable.
  static <T extends HasGeneric, U extends T> void typeVariableBound(U u) {
    consume(u.generic("hello"));
  }

  // The receiver's type is an intersection type.
  static void intersection(HasGenericInterface h) {
    consume(((HasGenericInterface & Marker) h).generic("hello"));
  }

  static void throwsBoth(boolean b) throws ExceptionA, ExceptionB {
    if (b) {
      throw new ExceptionA();
    }
    throw new ExceptionB();
  }

  // The receiver's type is a union type.
  @SuppressWarnings({
    "ainfertest", // only check WPI for crashes
    "confidential" // true positive: exception might be @UnknownConfidential
  })
  static void union(boolean b) {
    try {
      throwsBoth(b);
    } catch (ExceptionA | ExceptionB e) {
      consume(e.generic("hello"));
    }
  }
}
