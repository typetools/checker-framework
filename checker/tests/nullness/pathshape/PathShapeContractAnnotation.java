// The Path Shape Checker checks a class that mentions no Path or File type and writes no path shape
// qualifier, if the class calls or overrides a method that has a precondition or postcondition
// about a path shape qualifier.

import java.nio.file.Path;
import org.checkerframework.checker.nullness.qual.HasName;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.EnsuresQualifier;
import org.checkerframework.framework.qual.EnsuresQualifierIf;
import org.checkerframework.framework.qual.RequiresQualifier;

public class PathShapeContractAnnotation {
  @Nullable Path p;

  @RequiresQualifier(expression = "this.p", qualifier = HasName.class)
  void requiresName() {}

  @EnsuresQualifier(expression = "this.p", qualifier = HasName.class)
  void ensuresName() {
    this.p = Path.of("a");
  }

  @EnsuresQualifierIf(result = true, expression = "this.p", qualifier = HasName.class)
  boolean ensuresNameIf() {
    return false;
  }
}

class PathShapeContractAnnotationCall {
  void m(PathShapeContractAnnotation c) {
    // :: error: (contracts.precondition)
    c.requiresName();
  }
}

class PathShapeContractAnnotationPostcondition extends PathShapeContractAnnotation {
  @Override
  // :: error: (contracts.postcondition)
  void ensuresName() {}
}

class PathShapeContractAnnotationConditionalPostcondition extends PathShapeContractAnnotation {
  @Override
  boolean ensuresNameIf() {
    // :: error: (contracts.conditional.postcondition)
    return true;
  }
}
