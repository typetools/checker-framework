package org.checkerframework.framework.stub.inheritancea;

/**
 * A class whose protected member type is accessible outside this package only in its subclasses.
 * Used by {@code ToIndexFileConverterTest}.
 */
public class ProtectedBase {
  /** A protected member type. */
  protected static class Inner {}
}
