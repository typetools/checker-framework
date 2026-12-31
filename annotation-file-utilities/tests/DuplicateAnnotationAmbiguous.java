package org.checkerframework.afu.annotator.tests;

// This test ensures that no annotation is re-inserted, if it already existed in the original source
// code under its simple name, even if the .jaif file defines multiple annotations with that name.
public class DuplicateAnnotationAmbiguous {

  @Deprecated
  void m1() {}

  @java.lang.Deprecated
  void m2() {}

  void m3() {}

  @Member
  void m4() {}

  @Other.Deprecated
  void m5() {}

  // `Literal$Dollar` is a top-level annotation, so it is not the same as `Literal.Dollar`.
  @Literal$Dollar
  void m6() {}

  @interface Member {}
}

class Other {
  @interface Deprecated {}
}

@interface Literal$Dollar {}
