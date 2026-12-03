// The Path Shape Checker checks a class that mentions no Path or File type and writes no path shape
// qualifier, if the class declares a method or field whose path shape qualifier comes from a
// package default.

package pathshapedefaults;

class PathShapePackageDefaultReturn {
  Object m() {
    // :: error: (return)
    return new Object();
  }
}

class PathShapePackageDefaultField {
  // :: error: (assignment)
  Object field = new Object();
}
