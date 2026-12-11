package org.checkerframework.framework.testchecker.lib;

/**
 * A class with a package-private constant. A subclass in another package does not inherit the
 * constant.
 */
public class IntellijConstantParent {
  /** A package-private constant. */
  static final int LIMIT = 1;
}
