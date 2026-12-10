package org.checkerframework.framework.stub.dollar;

/** A class that declares a local class. Used by {@code ToIndexFileConverterTest}. */
public class LocalHost {
  /**
   * Declares a local class, whose binary name is {@code dollar.LocalHost$1Local}.
   *
   * @return an instance of the local class
   */
  Object declaresLocal() {
    // A local class, which has no declaring class but is not top-level.
    class Local {}
    return new Local();
  }
}
