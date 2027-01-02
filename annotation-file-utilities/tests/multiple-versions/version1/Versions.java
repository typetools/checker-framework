package org.checkerframework.afu.annotator.tests;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

// This is version 1 of the class.  See ../Makefile.
public class Versions {

  class UnboundedThenInterface<T> {}

  class UnboundedThenClass<T> {}

  class InterfaceThenUnbounded<T extends Comparable<T>> {}

  class InterfaceThenInterface<T extends Comparable<T>> {}

  class InterfaceThenClass<T extends Comparable<T>> {}

  class ClassThenUnbounded<T extends Number> {}

  class ClassThenInterface<T extends Number> {}
}

@Target(ElementType.TYPE_USE)
@interface VersionsA {}
