package org.checkerframework.javacutil;

import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Symtab;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.TypeTag;
import com.sun.tools.javac.model.JavacTypes;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.util.Context;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.JavaFileObject;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.BinaryName;
import org.checkerframework.checker.signature.qual.CanonicalName;
import org.plumelib.util.ArraySet;
import org.plumelib.util.CollectionsP;

/**
 * Utility methods for analyzing {@code Element}s. This complements {@link Elements}, providing
 * functionality that it does not.
 */
public final class ElementUtils {

  // Class cannot be instantiated.
  private ElementUtils() {
    throw new AssertionError("Class ElementUtils cannot be instantiated.");
  }

  /**
   * Returns the innermost type element that is, or encloses, the given element.
   *
   * <p>Note that in this code:
   *
   * <pre>{@code
   * class Outer {
   *   static class Inner {  }
   * }
   * }</pre>
   *
   * {@code Inner} has no enclosing type, but this method returns {@code Outer}.
   *
   * @param elem the enclosed element of a class
   * @return the innermost type element (possibly the argument itself), or null if {@code elem} is
   *     not, and is not enclosed by, a type element
   */
  public static @Nullable TypeElement enclosingTypeElement(Element elem) {
    Element result = elem;
    while (result != null && !isTypeElement(result)) {
      result = result.getEnclosingElement();
    }
    return (TypeElement) result;
  }

  /**
   * Returns the innermost type element enclosing the given element, that is different from the
   * element itself. By contrast, {@link #enclosingTypeElement} returns its argument if the argument
   * is a type element.
   *
   * @param elem the enclosed element of a class
   * @return the innermost type element, or null if no type element encloses {@code elem}
   */
  public static @Nullable TypeElement strictEnclosingTypeElement(Element elem) {
    Element enclosingElement = elem.getEnclosingElement();
    if (enclosingElement == null) {
      return null;
    }

    return enclosingTypeElement(enclosingElement);
  }

  /**
   * Returns the top-level type element that contains {@code element}.
   *
   * @param element the element whose enclosing type element to find
   * @return a type element containing {@code element} that isn't contained in another class
   */
  public static TypeElement toplevelEnclosingTypeElement(Element element) {
    TypeElement result = enclosingTypeElement(element);
    if (result == null) {
      return (TypeElement) element;
    }

    TypeElement enclosing = strictEnclosingTypeElement(result);
    while (enclosing != null) {
      result = enclosing;
      enclosing = strictEnclosingTypeElement(enclosing);
    }

    return result;
  }

  /**
   * Returns the binary name of the class enclosing {@code executableElement}.
   *
   * @param executableElement the ExecutableElement
   * @return the binary name of the class enclosing {@code executableElement}
   */
  public static @BinaryName String getEnclosingClassName(ExecutableElement executableElement) {
    return getBinaryName(((MethodSymbol) executableElement).enclClass());
  }

  /**
   * Returns the binary name of the class enclosing {@code variableElement}.
   *
   * @param variableElement the VariableElement
   * @return the binary name of the class enclosing {@code variableElement}
   */
  public static @BinaryName String getEnclosingClassName(VariableElement variableElement) {
    TypeElement enclosingType = enclosingTypeElement(variableElement);
    if (enclosingType == null) {
      throw new BugInCF("enclosingTypeElement(%s) is null", variableElement);
    }
    return getBinaryName(enclosingType);
  }

  /**
   * Returns the innermost package element enclosing the given element. The same effect as {@link
   * javax.lang.model.util.Elements#getPackageOf(Element)}. Returns the element itself if it is a
   * package.
   *
   * @param elem the enclosed element of a package
   * @return the innermost package element
   */
  public static PackageElement enclosingPackage(Element elem) {
    Element result = elem;
    while (result != null && result.getKind() != ElementKind.PACKAGE) {
      Element encl = result.getEnclosingElement();
      result = encl;
    }
    return (PackageElement) result;
  }

  /**
   * Returns the "parent" package element for the given package element. For package "A.B" it gives
   * "A". For package "A" it gives the default package. For the default package it returns null.
   *
   * <p>Note that packages are not enclosed within each other; we have to manually climb the
   * namespaces. Calling "enclosingPackage" on a package element returns the package element itself
   * again.
   *
   * @param elem the package to start from
   * @param elements the element utilities
   * @return the parent package element or {@code null}
   */
  public static @Nullable PackageElement parentPackage(PackageElement elem, Elements elements) {
    // The following might do the same thing:
    //   ((Symbol) elt).owner;
    // TODO: verify and see whether the change is worth it.
    String fqnstart = elem.getQualifiedName().toString();
    String fqn = fqnstart;
    if (fqn != null && !fqn.isEmpty()) {
      int dotPos = fqn.lastIndexOf('.');
      if (dotPos != -1) {
        return elements.getPackageElement(fqn.substring(0, dotPos));
      }
    }
    return null;
  }

  /**
   * Returns true if the element is a static element: a static field, static method, or static
   * class.
   *
   * @return true if element is static
   */
  public static boolean isStatic(Element element) {
    return element.getModifiers().contains(Modifier.STATIC);
  }

  /**
   * Returns true if the element is a final element: a final field, method, or final class.
   *
   * @return true if the element is final
   */
  public static boolean isFinal(Element element) {
    return element.getModifiers().contains(Modifier.FINAL);
  }

  /**
   * Returns true if the element is an effectively final element. A parameter of an abstract or
   * native method is effectively final, because the method has no body that could reassign it.
   *
   * @return true if the element is effectively final
   */
  public static boolean isEffectivelyFinal(Element element) {
    Symbol sym = (Symbol) element;
    if (sym.getEnclosingElement().getKind() == ElementKind.METHOD
        && (sym.getEnclosingElement().flags() & (Flags.ABSTRACT | Flags.NATIVE)) != 0) {
      return true;
    }
    return (sym.flags() & (Flags.FINAL | Flags.EFFECTIVELY_FINAL)) != 0;
  }

  /**
   * Returns the {@code TypeMirror} for usage of Element as a value. It returns the return type of a
   * method element, the class type of a constructor, or simply the type mirror of the element
   * itself.
   *
   * @param element the element whose type to obtain
   * @return the type for the element used as a value
   */
  @SuppressWarnings("nullness:dereference.of.nullable") // a constructor has an enclosing class
  public static TypeMirror getType(Element element) {
    if (element.getKind() == ElementKind.METHOD) {
      return ((ExecutableElement) element).getReturnType();
    } else if (element.getKind() == ElementKind.CONSTRUCTOR) {
      return enclosingTypeElement(element).asType();
    } else {
      return element.asType();
    }
  }

  /**
   * Returns the qualified name of the innermost class enclosing the provided {@code Element}.
   *
   * @param element an element enclosed by a class, or a {@code TypeElement}
   * @return the qualified {@code Name} of the innermost class enclosing the element
   */
  public static @Nullable Name getQualifiedClassName(Element element) {
    if (element.getKind() == ElementKind.PACKAGE) {
      PackageElement elem = (PackageElement) element;
      return elem.getQualifiedName();
    }

    TypeElement elem = enclosingTypeElement(element);
    if (elem == null) {
      return null;
    }

    return elem.getQualifiedName();
  }

  /**
   * Returns a verbose name that identifies the element.
   *
   * @param elt the element whose name to obtain
   * @return the qualified name of the given element
   */
  public static String getQualifiedName(Element elt) {
    if (elt.getKind() == ElementKind.PACKAGE || isTypeElement(elt)) {
      Name n = getQualifiedClassName(elt);
      if (n == null) {
        return "Unexpected element: " + elt;
      }
      return n.toString();
    } else {
      return getQualifiedName(elt.getEnclosingElement()) + "." + elt;
    }
  }

  /**
   * Returns the binary name of the given type.
   *
   * @param te a type
   * @return the binary name of the type
   */
  @SuppressWarnings("signature:return") // string manipulation
  public static @BinaryName String getBinaryName(TypeElement te) {
    Element enclosing = te.getEnclosingElement();
    String simpleName = te.getSimpleName().toString();
    if (enclosing == null) { // is this possible?
      return simpleName;
    }
    if (isTypeElement(enclosing)) {
      return getBinaryName((TypeElement) enclosing) + "$" + simpleName;
    } else if (enclosing.getKind() == ElementKind.PACKAGE) {
      PackageElement pe = (PackageElement) enclosing;
      if (pe.isUnnamed()) {
        return simpleName;
      } else {
        return pe.getQualifiedName() + "." + simpleName;
      }
    } else {
      // This case occurs for anonymous inner classes. Fall back to the flatname method.
      return ((ClassSymbol) te).flatName().toString();
    }
  }

  /**
   * Returns the canonical representation of the method declaration, which contains simple names of
   * the types only.
   *
   * @param element a method declaration
   * @return the simple name of the method, followed by the simple names of the formal parameter
   *     types
   */
  public static String getSimpleSignature(ExecutableElement element) {
    // note: constructor simple name is <init>
    StringJoiner sj = new StringJoiner(",", element.getSimpleName() + "(", ")");
    for (VariableElement paramElt : element.getParameters()) {
      sj.add(TypesUtils.simpleTypeName(paramElt.asType()));
    }
    return sj.toString();
  }

  /**
   * Returns a user-friendly name for the given method, which includes the name of the enclosing
   * type. Does not return {@code "<init>"} or {@code "<clinit>"} as {@link
   * ExecutableElement#getSimpleName()} does.
   *
   * @param element a method declaration
   * @return a user-friendly name for the method
   */
  public static CharSequence getSimpleDescription(ExecutableElement element) {
    CharSequence enclosingTypeName =
        getSimpleDescription((TypeElement) element.getEnclosingElement());
    Name methodName = element.getSimpleName();
    return switch (methodName.toString()) {
      case "<init>" -> enclosingTypeName + " constructor";
      case "<clinit>" -> "class initializer for " + enclosingTypeName;
      default -> enclosingTypeName + "." + methodName;
    };
  }

  /**
   * Returns a user-friendly name for the given type. Does not return the empty string as {@link
   * TypeElement#getSimpleName()} does for an anonymous class.
   *
   * @param element a type declaration
   * @return a user-friendly name for the type
   */
  public static CharSequence getSimpleDescription(TypeElement element) {
    Name simpleName = element.getSimpleName();
    if (!simpleName.isEmpty()) {
      return simpleName;
    }
    // An anonymous class has an empty simple name, so name it by its supertype: the interface it
    // implements if there is one, and otherwise the class it extends.
    List<? extends TypeMirror> interfaces = element.getInterfaces();
    TypeMirror supertype = interfaces.isEmpty() ? element.getSuperclass() : interfaces.get(0);
    return "anonymous " + TypesUtils.simpleTypeName(supertype);
  }

  /**
   * Returns true if the element is an element for 'java.lang.Object'.
   *
   * @param element the type element
   * @return true iff the element is java.lang.Object element
   */
  public static boolean isObject(TypeElement element) {
    return element.getQualifiedName().contentEquals("java.lang.Object");
  }

  /**
   * Returns true if the element is an element for 'java.lang.String'.
   *
   * @param element the type element
   * @return true iff the element is java.lang.String element
   */
  public static boolean isString(TypeElement element) {
    return element.getQualifiedName().contentEquals("java.lang.String");
  }

  /**
   * Returns true if the element is a reference to a compile-time constant.
   *
   * @param elt an element
   * @return true if the element is a reference to a compile-time constant
   */
  public static boolean isCompileTimeConstant(@Nullable Element elt) {
    return elt != null
        && (elt.getKind() == ElementKind.FIELD || elt.getKind() == ElementKind.LOCAL_VARIABLE)
        && ((VariableElement) elt).getConstantValue() != null;
  }

  /**
   * Returns true if a given element came from a source file.
   *
   * <p>By contrast, {@link ElementUtils#isElementFromByteCode(Element)} returns true if there is a
   * classfile for the given element, even if there is also a source file.
   *
   * @param element the element to check, or null
   * @return true if a source file containing the element is being compiled
   */
  public static boolean isElementFromSourceCode(@Nullable Element element) {
    if (element == null) {
      return false;
    }
    TypeElement enclosingClass = enclosingTypeElement(element);
    if (enclosingClass == null) {
      throw new BugInCF("enclosingClass(%s) is null", element);
    }
    return isElementFromSourceCodeImpl((Symbol.ClassSymbol) enclosingClass);
  }

  /**
   * Returns true if a given ClassSymbol came from a source file.
   *
   * <p>By contrast, {@link ElementUtils#isElementFromByteCode(Element)} returns true if there is a
   * classfile for the given element, even if there is also a source file.
   *
   * @param symbol the class to check
   * @return true if a source file containing the class is being compiled
   */
  private static boolean isElementFromSourceCodeImpl(Symbol.ClassSymbol symbol) {
    // This is a bit of a hack to avoid treating JDK as source files. JDK files' toUri() method
    // returns just the name of the file (e.g. "Object.java"), but any file actually being
    // compiled returns a file URI to the source file.
    return symbol.sourcefile != null
        && symbol.sourcefile.getKind() == JavaFileObject.Kind.SOURCE
        && symbol.sourcefile.toUri().toString().startsWith("file:");
  }

  /**
   * Returns true if the element is declared in ByteCode. Always returns false if elt is a package.
   *
   * @param elt some element
   * @return true if the element is declared in ByteCode
   */
  public static boolean isElementFromByteCode(@Nullable Element elt) {
    if (elt == null) {
      return false;
    }

    if (elt instanceof Symbol.ClassSymbol clss) {
      if (null != clss.classfile) {
        // The class file could be a .java file
        return clss.classfile.getKind() == JavaFileObject.Kind.CLASS;
      } else {
        return elt.asType().getKind().isPrimitive();
      }
    }
    return isElementFromByteCode(elt.getEnclosingElement());
  }

  /**
   * Returns the path to the source file containing {@code element}, which must be from source code.
   *
   * @param element the type element to look at
   * @return path to the source file containing {@code element}
   */
  public static String getSourceFilePath(TypeElement element) {
    return ((ClassSymbol) element).sourcefile.toUri().getPath();
  }

  /**
   * Returns the field of the class or {@code null} if not found.
   *
   * @param type the TypeElement to search
   * @param name name of a field
   * @return the VariableElement for the field if it was found, null otherwise
   */
  public static @Nullable VariableElement findFieldInType(TypeElement type, String name) {
    for (VariableElement field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
      if (field.getSimpleName().contentEquals(name)) {
        return field;
      }
    }
    return null;
  }

  /**
   * Returns the elements of the fields whose simple names are in {@code names} and are declared in
   * {@code type}.
   *
   * <p>If a field isn't declared in {@code type}, its element isn't included in the returned set.
   * If none of the fields is declared in {@code type}, the empty set is returned.
   *
   * @param type where to look for fields
   * @param names simple names of fields that might be declared in {@code type}
   * @return the elements of the fields whose simple names are {@code names} and are declared in
   *     {@code type}
   */
  public static Set<VariableElement> findFieldsInType(TypeElement type, Collection<String> names) {
    Set<VariableElement> results = ArraySet.newArraySetOrHashSet(names.size());
    for (VariableElement field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
      if (names.contains(field.getSimpleName().toString())) {
        results.add(field);
      }
    }
    return results;
  }

  /**
   * Returns non-private field elements, and side-effects {@code names} to remove them. For every
   * field name in {@code names} that is declared in {@code type} or a supertype, add its element to
   * the returned set and remove it from {@code names}.
   *
   * <p>When this routine returns, the combination of the return value and {@code names} has the
   * same cardinality, and represents the same fields, as {@code names} did when the method was
   * called.
   *
   * @param type where to look for fields
   * @param names simple names of fields that might be declared in {@code type} or a supertype.
   *     Names that are found are removed from this list.
   * @return the {@code VariableElement}s for non-private fields that are declared in {@code type}
   *     whose simple names were in {@code names} when the method was called
   */
  public static Set<VariableElement> findFieldsInTypeOrSuperType(
      TypeMirror type, Collection<String> names) {
    int origCardinality = names.size();
    Set<VariableElement> elements = ArraySet.newArraySetOrHashSet(origCardinality);
    findFieldsInTypeOrSuperType(type, names, elements);
    // Since `names` may contain duplicates, I don't trust the claim in the documentation about
    // cardinality.  (Does any code depend on the invariant, though?)
    if (origCardinality != names.size() + elements.size()) {
      throw new BugInCF(
          "Bad sizes: %d != %d + %d ; names=%s  elements=%s",
          origCardinality, names.size(), elements.size(), names, elements);
    }
    return elements;
  }

  /**
   * Side-effects both {@code foundFields} (which starts empty) and {@code notFound}, conceptually
   * moving elements from {@code notFound} to {@code foundFields}.
   */
  private static void findFieldsInTypeOrSuperType(
      TypeMirror type, Collection<String> notFound, Set<VariableElement> foundFields) {
    if (TypesUtils.isObject(type)) {
      return;
    }
    TypeElement elt = TypesUtils.getTypeElement(type);
    assert elt != null : "@AssumeAssertion(nullness): assumption";
    Set<VariableElement> fieldElts = findFieldsInType(elt, notFound);
    // Use a new list to avoid a ConcurrentModificationException.
    for (VariableElement field : new ArrayList<>(fieldElts)) {
      if (!field.getModifiers().contains(Modifier.PRIVATE)) {
        notFound.remove(field.getSimpleName().toString());
      } else {
        fieldElts.remove(field);
      }
    }
    foundFields.addAll(fieldElts);

    if (!notFound.isEmpty()) {
      findFieldsInTypeOrSuperType(elt.getSuperclass(), notFound, foundFields);
    }
  }

  /**
   * Returns true if {@code element} is "com.sun.tools.javac.comp.Resolve$SymbolNotFoundError".
   *
   * @param element the element to test
   * @return true if {@code element} is "com.sun.tools.javac.comp.Resolve$SymbolNotFoundError"
   */
  public static boolean isError(Element element) {
    return element.getClass().getName()
        == "com.sun.tools.javac.comp.Resolve$SymbolNotFoundError"; // interned
  }

  /**
   * Returns true if the given element needs a receiver for accesses. For example, an access to a
   * local variable does not require a receiver.
   *
   * @param element the element to test
   * @return true if the element requires a receiver for accesses
   */
  public static boolean hasReceiver(Element element) {
    if (element.getKind() == ElementKind.CONSTRUCTOR) {
      // The enclosing element of a constructor is the class it creates.
      // A constructor can only have a receiver if the class it creates has an outer type.
      TypeMirror t = element.getEnclosingElement().asType();
      return TypesUtils.hasEnclosingType(t);
    } else if (element.getKind() == ElementKind.FIELD) {
      if (isStatic(element)
          // Artificial fields in interfaces are not marked as static, so check that
          // the field is not declared in an interface.
          || element.getEnclosingElement().getKind().isInterface()) {
        return false;
      } else {
        // In constructors, the element for "this" is a non-static field, but that field
        // does not have a receiver.
        return !element.getSimpleName().contentEquals("this");
      }
    }
    return element.getKind() == ElementKind.METHOD && !isStatic(element);
  }

  /**
   * Returns a type's superclass, or null if it does not have a superclass (it is Object or an
   * interface, or the superclass is not on the classpath).
   *
   * @param typeElt a type element
   * @return the superclass of {@code typeElt}
   */
  public static @Nullable TypeElement getSuperClass(TypeElement typeElt) {
    TypeMirror superTypeMirror;
    try {
      superTypeMirror = typeElt.getSuperclass();
    } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf) {
      // Looking up a supertype failed. This sometimes happens when transitive dependencies
      // are not on the classpath.  As javac didn't complain, let's also not complain.
      return null;
    }

    if (superTypeMirror == null || superTypeMirror.getKind() == TypeKind.NONE) {
      return null;
    } else {
      return (TypeElement) ((DeclaredType) superTypeMirror).asElement();
    }
  }

  /**
   * Returns all type elements for the supertypes of the given type element. This is the transitive
   * closure of the extends and implements clauses.
   *
   * <p>TODO: can we learn from the implementation of
   * com.sun.tools.javac.model.JavacElements.getAllMembers(TypeElement)?
   *
   * @param type the type whose supertypes to return
   * @param elements the Element utilities
   * @return supertypes of {@code type}
   */
  public static List<TypeElement> getSuperTypes(TypeElement type, Elements elements) {

    if (type == null) {
      return Collections.emptyList();
    }

    List<TypeElement> superElems = new ArrayList<>();

    // Set up a stack containing `type`, which is our starting point.
    Deque<TypeElement> stack = new ArrayDeque<>();
    stack.push(type);

    while (!stack.isEmpty()) {
      TypeElement current = stack.pop();

      // For each direct supertype of the current type element, if it
      // hasn't already been visited, push it onto the stack and
      // add it to our superElems set.
      TypeElement supercls = getSuperClass(current);
      if (supercls != null) {
        if (!superElems.contains(supercls)) {
          stack.push(supercls);
          superElems.add(supercls);
        }
      }

      for (TypeMirror supertypeitf : current.getInterfaces()) {
        TypeElement superitf = (TypeElement) ((DeclaredType) supertypeitf).asElement();
        if (!superElems.contains(superitf)) {
          stack.push(superitf);
          superElems.add(superitf);
        }
      }
    }

    // Include java.lang.Object as implicit superclass for all classes and interfaces.
    TypeElement jlobject = elements.getTypeElement("java.lang.Object");
    if (!superElems.contains(jlobject)) {
      superElems.add(jlobject);
    }

    return Collections.unmodifiableList(superElems);
  }

  /**
   * Returns all type elements for the direct supertypes of the given type element. This is the
   * union of the extends and implements clauses.
   *
   * @param type the type whose supertypes to return
   * @param elements the Element utilities
   * @return direct supertypes of {@code type}
   */
  public static List<TypeElement> getDirectSuperTypeElements(TypeElement type, Elements elements) {
    TypeMirror superclass = type.getSuperclass();
    List<? extends TypeMirror> interfaces = type.getInterfaces();
    List<TypeElement> result = new ArrayList<>(interfaces.size() + 1);
    if (superclass.getKind() != TypeKind.NONE) {
      @SuppressWarnings("nullness:assignment") // Not null because the TypeKind is not NONE.
      @NonNull TypeElement superclassElement = TypesUtils.getTypeElement(superclass);
      result.add(superclassElement);
    }
    for (TypeMirror interfac : interfaces) {
      @SuppressWarnings("nullness:assignment") // every interface is a type
      @NonNull TypeElement interfaceElt = TypesUtils.getTypeElement(interfac);
      result.add(interfaceElt);
    }
    return result;
  }

  /**
   * Returns all fields declared in the given type or any superclass/interface.
   *
   * <p>TODO: should this use javax.lang.model.util.Elements.getAllMembers(TypeElement) instead of
   * our own getSuperTypes?
   *
   * @param type the type whose fields to return
   * @param elements the Element utilities
   * @return fields of {@code type}
   */
  public static List<VariableElement> getAllFieldsIn(TypeElement type, Elements elements) {
    // ElementFilter.fieldsIn returns a new list
    List<VariableElement> fields = ElementFilter.fieldsIn(type.getEnclosedElements());
    List<TypeElement> alltypes = getSuperTypes(type, elements);
    for (TypeElement atype : alltypes) {
      fields.addAll(ElementFilter.fieldsIn(atype.getEnclosedElements()));
    }
    return Collections.unmodifiableList(fields);
  }

  /**
   * Returns all enum constants declared in the given enumeration.
   *
   * @param type an Enum type
   * @return all enum constants declared in the given enumeration
   */
  public static List<VariableElement> getEnumConstants(TypeElement type) {
    List<? extends Element> enclosedElements = type.getEnclosedElements();
    List<VariableElement> enumConstants = new ArrayList<>(enclosedElements.size());
    for (Element e : enclosedElements) {
      if (e.getKind() == ElementKind.ENUM_CONSTANT) {
        enumConstants.add((VariableElement) e);
      }
    }
    return enumConstants;
  }

  /**
   * Returns all methods declared in the given type or any superclass/interface. Note that no
   * constructors will be returned.
   *
   * <p>TODO: should this use javax.lang.model.util.Elements.getAllMembers(TypeElement) instead of
   * our own getSuperTypes?
   *
   * @param type the type whose methods to return
   * @param elements the Element utilities
   * @return methods of {@code type}
   */
  public static List<ExecutableElement> getAllMethodsIn(TypeElement type, Elements elements) {
    // ElementFilter.fieldsIn returns a new list
    List<ExecutableElement> meths = ElementFilter.methodsIn(type.getEnclosedElements());

    List<TypeElement> alltypes = getSuperTypes(type, elements);
    for (TypeElement atype : alltypes) {
      meths.addAll(ElementFilter.methodsIn(atype.getEnclosedElements()));
    }
    return Collections.unmodifiableList(meths);
  }

  /**
   * Returns the no-argument constructor of the given type, or null if it has none.
   *
   * @param type a type
   * @return the type's no-argument constructor, or null if it has none
   */
  public static @Nullable ExecutableElement getNoArgumentConstructor(TypeElement type) {
    for (ExecutableElement constructor : ElementFilter.constructorsIn(type.getEnclosedElements())) {
      if (constructor.getParameters().isEmpty()) {
        return constructor;
      }
    }
    return null;
  }

  /**
   * Returns all nested/inner classes/interfaces declared in the given type.
   *
   * @param type a type
   * @return all nested/inner classes/interfaces declared in {@code type}
   */
  public static List<TypeElement> getAllTypeElementsIn(TypeElement type) {
    return ElementFilter.typesIn(type.getEnclosedElements());
  }

  /** The set of kinds that represent types. */
  private static final Set<ElementKind> typeElementKinds;

  static {
    typeElementKinds = EnumSet.noneOf(ElementKind.class);
    for (ElementKind kind : ElementKind.values()) {
      if (kind.isClass() || kind.isInterface()) {
        typeElementKinds.add(kind);
      }
    }
  }

  /**
   * Returns the set of kinds that represent classes.
   *
   * @return the set of kinds that represent classes
   */
  public static Set<ElementKind> typeElementKinds() {
    return typeElementKinds;
  }

  /**
   * Returns true if the given element is a type, i.e., a class, enum, interface, or annotation
   * type.
   *
   * @param element the element to test
   * @return true iff the kind of the given element is a type kind
   */
  public static boolean isTypeElement(Element element) {
    return typeElementKinds().contains(element.getKind());
  }

  /**
   * Returns true if the element is a type declaration.
   *
   * @param elt the element to test
   * @return true if the argument is a type declaration
   */
  public static boolean isTypeDeclaration(Element elt) {
    return isTypeElement(elt) || elt.getKind() == ElementKind.TYPE_PARAMETER;
  }

  /** The set of kinds that represent local variables. */
  private static final Set<ElementKind> localVariableElementKinds =
      EnumSet.of(
          ElementKind.LOCAL_VARIABLE,
          ElementKind.RESOURCE_VARIABLE,
          ElementKind.EXCEPTION_PARAMETER,
          ElementKind.BINDING_VARIABLE);

  /**
   * Returns true if the element is a local variable. This method treats resource variables,
   * exception parameters, and binding variables as local variables.
   *
   * @param elt the element to test
   * @return true if the argument is a local variable
   */
  public static boolean isLocalVariable(Element elt) {
    return localVariableElementKinds.contains(elt.getKind());
  }

  /**
   * Returns true if the element is a binding variable.
   *
   * <p>This implementation compiles and runs under JDK 8 and 11 as well as versions that contain
   * {@code ElementKind.BINDING_VARIABLE}.
   *
   * @param element the element to test
   * @return true if the element is a binding variable
   * @deprecated Use {@link ElementKind#BINDING_VARIABLE}
   */
  @Deprecated(forRemoval = true, since = "4.0.0")
  public static boolean isBindingVariable(Element element) {
    return element.getKind() == ElementKind.BINDING_VARIABLE;
  }

  /**
   * Returns true if the element is a record accessor method.
   *
   * @param methodElement a method element
   * @return true if the element is a record accessor method
   */
  public static boolean isRecordAccessor(ExecutableElement methodElement) {
    // Can only be a record accessor if it has no parameters.
    if (!methodElement.getParameters().isEmpty()) {
      return false;
    }

    TypeElement enclosing = (TypeElement) methodElement.getEnclosingElement();
    if (enclosing.getKind() == ElementKind.RECORD) {
      String methodName = methodElement.getSimpleName().toString();
      List<? extends Element> encloseds = enclosing.getEnclosedElements();
      for (Element enclosed : encloseds) {
        if (enclosed.getKind() == ElementKind.RECORD_COMPONENT
            && enclosed.getSimpleName().toString().equals(methodName)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if the given {@link Element} is part of a record that has been automatically
   * generated by the compiler. This can be a field that is derived from the record's header field
   * list, or an automatically generated canonical constructor.
   *
   * <p>This method returns false for every member of a record that was read from bytecode, because
   * it relies on javac flags that are not stored in class files.
   *
   * @param e the {@link Element} for a member of a record
   * @return true if the given element is generated by the compiler
   */
  public static boolean isAutoGeneratedRecordMember(Element e) {
    if (!(e instanceof Symbol sym)) {
      return false;
    }
    // Generated constructors seem to get GENERATEDCONSTR even though the documentation
    // seems to imply they would get GENERATED_MEMBER like the fields do.
    return (sym.flags() & (Flags.GENERATED_MEMBER | Flags.GENERATEDCONSTR)) != 0;
  }

  /**
   * Returns true if a method Element matches a signature.
   *
   * <p>Note: Matching the receiver type must be done elsewhere as the Element receiver type is only
   * populated when annotated.
   *
   * @param method the method Element to be tested
   * @param methodName the goal method name
   * @param parameters the goal formal parameter Classes
   * @return true if the method matches the methodName and parameters
   */
  public static boolean matchesElement(
      ExecutableElement method, String methodName, Class<?>... parameters) {

    if (!method.getSimpleName().contentEquals(methodName)) {
      return false;
    }

    if (method.getParameters().size() != parameters.length) {
      return false;
    } else {
      for (int i = 0; i < method.getParameters().size(); i++) {
        if (!method.getParameters().get(i).asType().toString().equals(parameters[i].getName())) {

          return false;
        }
      }
    }

    return true;
  }

  /**
   * Returns true if the given element is, or overrides, {@code method}.
   *
   * @param questioned an element that might override {@code method}
   * @param method a method that might be overridden
   * @param env the processing environment
   * @return true if {@code questioned} is, or overrides, {@code method}
   */
  public static boolean isMethod(
      ExecutableElement questioned, @Nullable ExecutableElement method, ProcessingEnvironment env) {
    if (method == null) {
      return false;
    }
    return questioned.equals(method)
        || env.getElementUtils()
            .overrides(questioned, method, (TypeElement) questioned.getEnclosingElement());
  }

  /**
   * Given an annotation name, returns true if the element has the annotation of that name.
   *
   * <p>It is more efficient to use {@code Element#getAnnotation(Class)}, but note that both methods
   * ignore types from annotation files, such as stub or ajava files.
   *
   * <p>To include types from annotation files, use {@code AnnotatedTypeFactory#fromElement} or
   * {@code AnnotatedTypeFactory#getDeclAnnotations}.
   *
   * @param element the element
   * @param annotName name of the annotation
   * @return true if the element has the annotation of that name
   */
  public static boolean hasAnnotation(Element element, String annotName) {
    for (AnnotationMirror anm : element.getAnnotationMirrors()) {
      if (AnnotationUtils.areSameByName(anm, annotName)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the TypeElement for the given class.
   *
   * @param processingEnv the processing environment
   * @param clazz a class
   * @return the TypeElement for the class
   */
  public static TypeElement getTypeElement(ProcessingEnvironment processingEnv, Class<?> clazz) {
    @CanonicalName String className = clazz.getCanonicalName();
    if (className == null) {
      throw new BugInCF("Anonymous class " + clazz + " has no canonical name");
    }
    return processingEnv.getElementUtils().getTypeElement(className);
  }

  /**
   * Returns all the supertypes of a given type, including the type itself. The result includes both
   * superclasses and implemented interfaces.
   *
   * @param type a type
   * @param env the processing environment
   * @return list including the type and all its supertypes, with a guarantee that direct supertypes
   *     (i.e. those that appear in extends or implements clauses) appear before indirect supertypes
   */
  public static List<TypeElement> getAllSupertypes(TypeElement type, ProcessingEnvironment env) {
    Context ctx = ((JavacProcessingEnvironment) env).getContext();
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(ctx);
    return CollectionsP.<Type, TypeElement>mapList(
        t -> (TypeElement) t.tsym, javacTypes.closure(((Symbol) type).type));
  }

  /**
   * Resolves a call {@code receiver.methodName()}, where {@code receiver} is an expression of type
   * {@code receiverType}: returns the no-argument instance method that the call invokes, or null if
   * there is no such method or the method is private or has variable arity.
   *
   * <p>This method considers only non-private methods that have no formal parameters. Therefore, it
   * is incomplete but not unsound. A non-null result that is accessible from the call site is
   * always a method that compile-time resolution may choose, but the result is null for some legal
   * calls: a call to a private method (legal within the top-level class that declares the method),
   * a call that invokes a variable-arity method such as {@code methodName(Object...)}, and a call
   * whose receiver is not of a declared type, an intersection type, a union type, or a type
   * variable whose upper bound is one of those. For example, the result is null for {@code
   * a.clone()} where {@code a} is an array. Thus, a null result does not imply that the call is
   * illegal.
   *
   * <p>If {@code receiverType} inherits several abstract methods with the same signature, none of
   * which overrides another, then JLS 15.12.2.5 permits choosing any of those that have the most
   * specific return type. Among them, this method prefers one that is not generic, so the result
   * might be a different declaration from the one that javac chooses, even when both have the same
   * signature and return type as members of {@code receiverType}. For example, if abstract class
   * {@code C} extends {@code Base}, which declares {@code Object get()}, and implements the raw
   * type {@code I}, which declares {@code <U> Object get()}, then javac might choose {@code
   * I.get()} but this method returns {@code Base.get()}. Therefore, a caller that reads declaration
   * annotations must not assume that the result is javac's choice; it can use {@link
   * #mostSpecificNoArgumentMethods} to examine every declaration that the call might invoke.
   *
   * <p>This method does not know where the call is, so it does not check that the result is
   * accessible from the call site. For example, the result might be a package-private method that
   * {@code receiverType} inherits, even though the call is in a different package. Then the result
   * is not the method that the call invokes: the call might invoke an accessible variable-arity
   * method, such as {@code methodName(Object...)}, or be illegal. A caller that needs the guarantee
   * must check accessibility separately.
   *
   * <p>This is compile-time resolution (JLS 15.12.3). It resolves overloading, not overriding. The
   * result is the most specific declaration among {@code receiverType} and its supertypes, but at
   * run time the call might dispatch to an overriding method in a subtype of {@code receiverType}.
   *
   * <p>If {@code receiverType} inherits the method from multiple unrelated interfaces, the result
   * is one of those methods. Use {@link #mostSpecificNoArgumentMethods} to obtain all of them.
   *
   * <p>If several abstract methods are equally specific, javac chooses one of them but gives the
   * call only the checked exceptions that all of them may throw. In that case, the {@code throws}
   * clause of the result might be too large; use {@link #getThrownTypesOfNoArgumentCall} to obtain
   * the effective throws clause of the call.
   *
   * @param receiverType the type of the receiver expression
   * @param methodName the name of the method
   * @param env the processing environment
   * @return the method that the call invokes, or null if {@code receiverType} has no such method,
   *     the call invokes a private or variable-arity method, or {@code receiverType} is an array
   *     type or another kind of type that this method does not support
   * @see #mostSpecificNoArgumentMethods
   */
  public static @Nullable ExecutableElement resolveNoArgumentCall(
      TypeMirror receiverType, String methodName, ProcessingEnvironment env) {
    List<MethodSymbol> methods = resolveNoArgumentCallMethods(receiverType, methodName, env, true);
    return methods == null ? null : methods.get(0);
  }

  /**
   * Resolves a call {@code receiver.methodName()} as {@link #resolveNoArgumentCall} does, but
   * returns every declaration that the invoked method might be. The first element is the result of
   * {@link #resolveNoArgumentCall}. If {@code receiverType} inherits several abstract or default
   * methods with the same signature, none of which overrides another, as when it is an intersection
   * type whose bounds each declare the method, then the first element is the one that {@link
   * #resolveNoArgumentCall} chooses, and the other elements are the rest of them. Every method that
   * the call dispatches to at run time overrides each of them, so it obeys the specification of
   * each of them. Otherwise, the result has one element.
   *
   * <p>That a method obeys the specification of each method that it overrides is an assumption, as
   * it is for an explicit call. It can be violated if a class inherits an implementation from a
   * superclass that does not implement an interface that the class implements: the implementation
   * overrides the interface's method only in the class, where no declaration is checked against the
   * interface's specification.
   *
   * <p>As {@link #resolveNoArgumentCall} explains, the first element might be a different
   * declaration from the one that javac chooses, even when both have the same signature and return
   * type as members of {@code receiverType}. A caller that reads declaration annotations must not
   * assume that the first element is javac's choice, but javac's choice is always in the result.
   *
   * @param receiverType the type of the receiver expression
   * @param methodName the name of the method
   * @param env the processing environment
   * @return the declarations that the call invokes, with the result of {@link
   *     #resolveNoArgumentCall} first, or the empty list if {@link #resolveNoArgumentCall} returns
   *     null
   */
  public static List<ExecutableElement> mostSpecificNoArgumentMethods(
      TypeMirror receiverType, String methodName, ProcessingEnvironment env) {
    List<MethodSymbol> methods = resolveNoArgumentCallMethods(receiverType, methodName, env, true);
    return methods == null ? Collections.emptyList() : Collections.unmodifiableList(methods);
  }

  /**
   * Returns the effective throws clause of a call {@code receiver.methodName()}, where {@code
   * receiver} is an expression of type {@code receiverType}. Like any throws clause, the result
   * contains every exception type that is declared, including any unchecked one, such as {@code
   * IllegalStateException} for {@code void close() throws IllegalStateException}; this method does
   * not filter out unchecked types. The call invokes the method that {@link #resolveNoArgumentCall}
   * returns, but the result of this method can differ from that method's throws clause in two ways.
   * First, it is expressed as a member of the receiver's type, so it might be {@code IOException}
   * where the declaration says {@code E}. Second, if the receiver's type inherits several abstract
   * methods with the same signature, javac merges them into one whose throws clause is the
   * intersection of theirs (JLS 15.12.2.5). For example, if the receiver's type inherits {@code
   * void close()} and {@code void close() throws IOException}, then the call throws no checked
   * exception. Before the intersection, each other throws clause is adapted to that of the merged
   * method that javac chooses, as javac does: it is erased if that method's type as a member of the
   * receiver's type is not generic but some merged method is, and its method type parameters are
   * replaced by those of that method if both are generic. The adaptation is asymmetric, so the
   * intersection depends on which method javac chooses. That method might differ from {@link
   * #resolveNoArgumentCall}'s result, which prefers a method that is not generic. Unlike javac,
   * this method intersects only the checked exception types: the result contains every unchecked
   * exception type that some merged method declares. Such a type is erased only if it mentions a
   * type parameter of its method, so a type variable of the receiver's class, such as {@code F
   * extends RuntimeException}, remains {@code F}. The result contains a type even if it is a
   * subtype of another type in the result, because each type labels its own exceptional edge in a
   * CFG, and a client might treat the labels differently. For example, if both merged methods
   * declare {@code throws Exception, IOException}, then the result is {@code [Exception,
   * IOException]}, and if both declare {@code throws RuntimeException, IllegalStateException}, then
   * the result is {@code [RuntimeException, IllegalStateException]}.
   *
   * <p>Also unlike javac, if several methods are merged, the result covers each checked exception
   * type that is in the intersection of the erasures of their throws clauses, as members of the
   * receiver's type. For example, suppose that {@code R<E extends Exception, F extends Exception>}
   * inherits {@code void close() throws E} and {@code void close() throws F}. If the receiver's
   * type is {@code R<?, ?>}, then javac computes an empty intersection, because the two captured
   * type variables are unrelated. But both might denote {@code IOException}, so the result is
   * {@code [Exception]}.
   *
   * <p>The result is the throws clause before method type inference. For {@code <E extends
   * Exception> void read() throws E}, the result is {@code [E]}, even though Java infers {@code
   * RuntimeException} for {@code E} at a call {@code r.read()}.
   *
   * @param receiverType the type of the receiver expression
   * @param methodName the name of the method
   * @param env the processing environment
   * @return the exception types in the call's effective throws clause, expressed as members of
   *     {@code receiverType} and including every declared unchecked exception type, or null if
   *     {@link #resolveNoArgumentCall} returns null
   */
  public static @Nullable List<TypeMirror> getThrownTypesOfNoArgumentCall(
      TypeMirror receiverType, String methodName, ProcessingEnvironment env) {
    // Use javac's choice among merged methods, not resolveNoArgumentCall's.  For example, if the
    // receiver's type is `C<E>`, where `C<E extends Exception>` extends `B<E>` and raw `A`, whose
    // declarations are `void close() throws E` and `<U> void close() throws IOException`, then
    // javac might choose `A.close()`.  It erases the other throws clause to `Exception`, and the
    // intersection is `[IOException]`.  Starting from `B.close()` would erase `IOException` to
    // itself, and the intersection of `[E]` and `[IOException]` would be empty.
    List<MethodSymbol> methods = resolveNoArgumentCallMethods(receiverType, methodName, env, false);
    if (methods == null) {
      return null;
    }
    Context ctx = InternalUtils.getJavacContext(env);
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(ctx);
    Type site = javacTypes.capture((Type) TypesUtils.upperBoundForMemberLookup(receiverType));
    MergedThrowsClauses merged = mergeThrowsClauses(methods, site, javacTypes);
    if (methods.size() == 1) {
      return new ArrayList<>(merged.intersection());
    }
    // Java requires an overriding method to throw only the checked exceptions that the overridden
    // method permits, but it imposes no such rule on unchecked exceptions.  So, unlike javac,
    // retain every unchecked exception type that some merged method declares, even if a type in
    // the result is a supertype of it.  Take the unchecked types only from `merged.clauses()`, not
    // from the intersection, which might contain the erasure of a type variable of the receiver's
    // class, such as `RuntimeException` for `F extends RuntimeException`.
    Symtab symtab = Symtab.instance(ctx);
    List<Type> result = new ArrayList<>();
    for (Type t : merged.intersection()) {
      if (!isUncheckedException(t, symtab, javacTypes)) {
        result.add(t);
      }
    }
    result.addAll(uncoveredCheckedTypes(merged.clauses(), result, symtab, javacTypes));
    for (com.sun.tools.javac.util.List<Type> clause : merged.clauses()) {
      for (Type t : clause) {
        if (isUncheckedException(t, symtab, javacTypes)) {
          addIfAbsent(t, result, javacTypes);
        }
      }
    }
    return new ArrayList<>(result);
  }

  /**
   * Returns the abstract and default methods that javac merges when it resolves a call to {@code
   * method}: among {@code method} itself and each other method that {@code site} inherits and that
   * has the same signature, those that no other such method overrides.
   *
   * @param method the abstract or default method that a call invokes
   * @param site the captured upper bound of the type of the call's receiver
   * @param javacTypes the javac type utilities
   * @return the methods that javac merges; the first element is {@code method}, unless another
   *     method overrides it
   */
  private static List<MethodSymbol> mergedAbstractMethods(
      MethodSymbol method, Type site, com.sun.tools.javac.code.Types javacTypes) {
    Type methodType = javacTypes.memberType(site, method);
    List<MethodSymbol> candidates = new ArrayList<>();
    candidates.add(method);
    Set<Symbol.TypeSymbol> visited = new HashSet<>();
    Deque<Type> worklist = new ArrayDeque<>();
    worklist.add(site);
    while (!worklist.isEmpty()) {
      Type type = worklist.remove();
      if (!visited.add(type.tsym)) {
        continue;
      }
      for (Symbol member : type.tsym.members().getSymbolsByName(method.name)) {
        if (member instanceof MethodSymbol m
            && !m.equals(method)
            && isAbstract(m)
            && (m.flags() & (Flags.STATIC | Flags.PRIVATE | Flags.SYNTHETIC)) == 0
            && m.isInheritedIn(site.tsym, javacTypes)
            && javacTypes.isSubSignature(methodType, javacTypes.memberType(site, m))) {
          candidates.add(m);
        }
      }
      worklist.addAll(javacTypes.directSupertypes(type));
    }
    List<MethodSymbol> result = new ArrayList<>(candidates.size());
    for (MethodSymbol m : candidates) {
      if (!isOverriddenByAny(m, candidates, javacTypes)) {
        result.add(m);
      }
    }
    return result;
  }

  /**
   * The throws clauses of methods that javac merges, as members of the receiver's type.
   *
   * @param intersection the intersection of the throws clauses, as javac computes it, except that
   *     it contains a type even if it is a subtype of another type in it
   * @param clauses the throws clause of each method, expressed in terms of the type parameters of
   *     the first method
   */
  private record MergedThrowsClauses(
      com.sun.tools.javac.util.List<Type> intersection,
      List<com.sun.tools.javac.util.List<Type>> clauses) {}

  /**
   * Intersects the throws clauses of methods that javac merges.
   *
   * @param methods a non-empty list of methods with the same signature; the first is the one that
   *     javac chooses
   * @param site the captured upper bound of the receiver's type, which inherits the methods
   * @param javacTypes the javac type utilities
   * @return the throws clauses of the methods, and their intersection
   */
  private static MergedThrowsClauses mergeThrowsClauses(
      List<MethodSymbol> methods, Type site, com.sun.tools.javac.code.Types javacTypes) {
    MethodSymbol method = methods.get(0);
    Type methodType = javacTypes.memberType(site, method);
    com.sun.tools.javac.util.List<Type> thrownTypes = methodType.getThrownTypes();
    boolean anyIsGeneric = false;
    for (MethodSymbol m : methods) {
      if (!m.getTypeParameters().isEmpty()) {
        anyIsGeneric = true;
      }
    }
    // Every throws clause of a merged method, expressed in terms of the type parameters of
    // `method`.
    List<com.sun.tools.javac.util.List<Type>> allThrownTypes = new ArrayList<>(methods.size());
    allThrownTypes.add(thrownTypes);
    // This loop mimics javac's Types.mergeAbstracts.  Like javac, it drops a thrown type that is
    // not a subtype of some type in the other throws clause, even if the two types can denote the
    // same exception class at run time.  For example, if the receiver's type is `R<?, ?>`, where
    // `R<E extends Exception, F extends Exception>` inherits `void close() throws E` and
    // `void close() throws F`, then the two captured type variables are unrelated, and
    // `thrownTypes` contains no checked exception.  javac permits such a call where no handler for
    // `IOException` exists, but an implementation of `R<IOException, IOException>` can throw
    // `IOException`.  uncoveredCheckedTypes returns the types that javac drops for that reason.
    for (MethodSymbol other : methods.subList(1, methods.size())) {
      Type otherType = javacTypes.memberType(site, other);
      com.sun.tools.javac.util.List<Type> otherThrownTypes = otherType.getThrownTypes();
      // Test `methodType`, not `method`:  if the receiver's type is raw, `methodType` is erased and
      // has no type arguments even though `method` is generic.
      if (!methodType.getTypeArguments().isEmpty()) {
        // Express the thrown types in terms of the type parameters of `method`.
        otherThrownTypes =
            javacTypes.subst(
                otherThrownTypes, otherType.getTypeArguments(), methodType.getTypeArguments());
        allThrownTypes.add(otherThrownTypes);
      } else if (anyIsGeneric) {
        // For the restoration of unchecked types below, erase only the types that mention a type
        // parameter of `other`, which is not in scope at the call.  Javac erases every type, which
        // would replace a type variable of the receiver's class, such as `F extends
        // RuntimeException`, by its bound.
        com.sun.tools.javac.util.List<Type> otherTypeParameters = otherType.getTypeArguments();
        List<Type> partlyErased = new ArrayList<>(otherThrownTypes.size());
        for (Type t : otherThrownTypes) {
          partlyErased.add(t.containsAny(otherTypeParameters) ? javacTypes.erasure(t) : t);
        }
        allThrownTypes.add(com.sun.tools.javac.util.List.from(partlyErased));
        otherThrownTypes = javacTypes.erasure(otherThrownTypes);
      } else {
        allThrownTypes.add(otherThrownTypes);
      }
      thrownTypes = intersectThrownTypes(thrownTypes, otherThrownTypes, javacTypes);
    }
    return new MergedThrowsClauses(thrownTypes, allThrownTypes);
  }

  /**
   * Returns the exception types that an explicit call may throw: those in the type of the method at
   * the call site, plus the checked ones that javac drops when it merges several declarations.
   *
   * <p>If the receiver's type inherits several abstract methods with the same signature, none of
   * which overrides another, then javac gives the call the intersection of their throws clauses. As
   * {@link #getThrownTypesOfNoArgumentCall} explains, javac drops a type that is not a subtype of
   * some type in each other throws clause, even if the types can denote the same exception class at
   * run time. For example, suppose that {@code R<E extends Exception, F extends Exception>}
   * inherits {@code void m() throws E} and {@code void m() throws F}. If {@code r} has type {@code
   * R<?, ?>}, then javac computes an empty throws clause for {@code r.m()}, but the result of this
   * method is {@code [Exception]}.
   *
   * <p>Unlike {@link #getThrownTypesOfNoArgumentCall}, this method permits the call to have
   * arguments, and its result reflects method type inference.
   *
   * @param callSiteThrownTypes the thrown types in the type of the method at the call site
   * @param method the method that javac chose for the call
   * @param receiverType the type of the call's receiver
   * @param env the processing environment
   * @return the exception types that the call may throw
   */
  public static List<? extends TypeMirror> withMergedCheckedThrownTypes(
      List<? extends TypeMirror> callSiteThrownTypes,
      ExecutableElement method,
      TypeMirror receiverType,
      ProcessingEnvironment env) {
    // When javac merges methods, it might create a new symbol whose throws clause is the
    // intersection.  Its base symbol is the declaration.
    MethodSymbol chosen = (MethodSymbol) ((MethodSymbol) method).baseSymbol();
    // javac merges only abstract and default methods.  If any of the throws clauses is empty, then
    // the call throws no checked exception.
    if (!isAbstract(chosen) || chosen.getThrownTypes().isEmpty()) {
      return callSiteThrownTypes;
    }
    TypeMirror upperBound = TypesUtils.upperBoundForMemberLookup(receiverType);
    if (upperBound.getKind() != TypeKind.DECLARED
        && upperBound.getKind() != TypeKind.INTERSECTION) {
      return callSiteThrownTypes;
    }
    Context ctx = InternalUtils.getJavacContext(env);
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(ctx);
    Type site = javacTypes.capture((Type) upperBound);
    List<MethodSymbol> methods = mergedAbstractMethods(chosen, site, javacTypes);
    if (methods.size() <= 1) {
      return callSiteThrownTypes;
    }

    Type chosenType = javacTypes.memberType(site, chosen);
    List<com.sun.tools.javac.util.List<Type>> clauses = new ArrayList<>(methods.size());
    for (MethodSymbol m : methods) {
      Type mType = javacTypes.memberType(site, m);
      com.sun.tools.javac.util.List<Type> clause = mType.getThrownTypes();
      if (!chosenType.getTypeArguments().isEmpty()) {
        // `chosen` is generic, so every method in `methods` is, and so is every implementation.  An
        // implementation cannot assume that its own type parameter is related to any type other
        // than
        // the parameter's bounds, so javac's intersection is right about the type parameter.  The
        // call-site type contains the type argument, which might be inferred to be
        // RuntimeException, so do not use the type parameter's erasure.
        List<Type> withoutTypeParameters = new ArrayList<>(clause.size());
        for (Type t : clause) {
          if (!t.containsAny(mType.getTypeArguments())) {
            withoutTypeParameters.add(t);
          }
        }
        clause = com.sun.tools.javac.util.List.from(withoutTypeParameters);
      }
      clauses.add(clause);
    }

    List<Type> covered = new ArrayList<>(callSiteThrownTypes.size());
    for (TypeMirror t : callSiteThrownTypes) {
      covered.add((Type) t);
    }
    List<Type> uncovered =
        uncoveredCheckedTypes(clauses, covered, Symtab.instance(ctx), javacTypes);
    if (uncovered.isEmpty()) {
      return callSiteThrownTypes;
    }
    List<TypeMirror> result = new ArrayList<>(callSiteThrownTypes);
    result.addAll(uncovered);
    return result;
  }

  /**
   * Returns each checked exception type that is in the intersection of the erasures of the given
   * throws clauses, but that {@code covered} does not cover.
   *
   * <p>Two unrelated type variables, or a type variable and a class, can denote the same exception
   * class at run time if their erasures are related. javac's intersection of the throws clauses
   * lacks such a type. The result is empty if no throws clause contains a type variable and {@code
   * covered} contains the intersection of the throws clauses, because an exception class is not
   * generic and so is its own erasure.
   *
   * @param clauses the throws clauses of merged methods; must be non-empty
   * @param covered exception types; the result contains no subtype of the erasure of any of them
   * @param symtab the javac symbol table
   * @param javacTypes the javac type utilities
   * @return the checked exception types that all the erased clauses permit and that {@code covered}
   *     does not cover, without duplicates
   */
  private static List<Type> uncoveredCheckedTypes(
      List<com.sun.tools.javac.util.List<Type>> clauses,
      List<Type> covered,
      Symtab symtab,
      com.sun.tools.javac.code.Types javacTypes) {
    com.sun.tools.javac.util.List<Type> erasedIntersection = javacTypes.erasure(clauses.get(0));
    for (com.sun.tools.javac.util.List<Type> clause : clauses.subList(1, clauses.size())) {
      erasedIntersection =
          intersectThrownTypes(erasedIntersection, javacTypes.erasure(clause), javacTypes);
    }
    com.sun.tools.javac.util.List<Type> erasedCovered =
        javacTypes.erasure(com.sun.tools.javac.util.List.from(covered));
    List<Type> result = new ArrayList<>();
    for (Type t : erasedIntersection) {
      if (!isUncheckedException(t, symtab, javacTypes)
          && !isSubtypeOfAny(t, erasedCovered, javacTypes)) {
        addIfAbsent(t, result, javacTypes);
      }
    }
    return result;
  }

  /**
   * Returns true if {@code t} is an unchecked exception type: a subtype of {@code RuntimeException}
   * or {@code Error}.
   *
   * @param t an exception type
   * @param symtab the javac symbol table
   * @param javacTypes the javac type utilities
   * @return true if {@code t} is an unchecked exception type
   */
  private static boolean isUncheckedException(
      Type t, Symtab symtab, com.sun.tools.javac.code.Types javacTypes) {
    return javacTypes.isSubtype(t, symtab.runtimeExceptionType)
        || javacTypes.isSubtype(t, symtab.errorType);
  }

  /**
   * Returns the exception types that the implicit {@code close()} call of a try-with-resources
   * statement may throw, for a resource of the given type, as javac's Flow computes them, except
   * for the differences from javac that {@link #getThrownTypesOfNoArgumentCall} describes.
   *
   * <p>This is the result of {@link #getThrownTypesOfNoArgumentCall}, unless the resource's type is
   * an intersection type, such as the type of {@code r} in {@code try (var r = (A & C) x)}. Then
   * javac resolves {@code close()} separately on each component of the intersection type that is a
   * subtype of {@link AutoCloseable}, and the call may throw every exception that any of those
   * resolutions permits. For example, if the interface {@code A} extends {@link AutoCloseable} and
   * declares {@code close() throws IOException}, and the interface {@code C} extends {@link
   * AutoCloseable} and declares {@code close() throws FileNotFoundException}, then the result
   * contains {@code IOException}, though {@link #getThrownTypesOfNoArgumentCall} returns the
   * intersection of the two {@code throws} clauses, {@code FileNotFoundException}. The result also
   * contains {@code FileNotFoundException}: it contains a type even if it is a subtype of another
   * type in the result, because each type labels its own exceptional edge in a CFG. A type variable
   * is not an intersection type, even if its bound is, so for a type variable the result is that of
   * {@link #getThrownTypesOfNoArgumentCall}.
   *
   * <p>If the resource is a multi-catch parameter, as {@code e} in {@code catch (A | B e)}, then
   * its type is a union type, and javac uses the least upper bound of the alternatives, which might
   * be an intersection type.
   *
   * @param resourceType the type of a resource of a try-with-resources statement
   * @param env the processing environment
   * @return the exception types that the implicit {@code close()} call is declared to throw, or
   *     null if {@link #resolveNoArgumentCall} finds no {@code close()} method for the resource
   */
  public static @Nullable List<TypeMirror> resolveTryWithResourcesCloseThrownTypes(
      TypeMirror resourceType, ProcessingEnvironment env) {
    Type type = (Type) resourceType;
    if (type.getKind() == TypeKind.UNION) {
      // Do not use TypesUtils.upperBoundForMemberLookup, which would also replace a type variable
      // such as `K extends I & J` by its intersection bound.
      type = ((Type.UnionClassType) type).getLub();
    }
    if (!type.isCompound()) {
      return getThrownTypesOfNoArgumentCall(type, "close", env);
    }
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(env));
    TypeElement autoCloseable = env.getElementUtils().getTypeElement("java.lang.AutoCloseable");
    assert autoCloseable != null : "@AssumeAssertion(nullness): AutoCloseable is in java.base";
    List<Type> result = new ArrayList<>();
    boolean anyCloseable = false;
    // As in javac's Flow.visitTry, the components are the superclass and the interfaces.
    for (Type component : javacTypes.interfaces(type).prepend(javacTypes.supertype(type))) {
      if (javacTypes.asSuper(component, (Symbol) autoCloseable) != null) {
        List<TypeMirror> thrownTypes = getThrownTypesOfNoArgumentCall(component, "close", env);
        if (thrownTypes == null) {
          continue;
        }
        anyCloseable = true;
        for (TypeMirror thrown : thrownTypes) {
          addIfAbsent((Type) thrown, result, javacTypes);
        }
      }
    }
    if (!anyCloseable) {
      return null;
    }
    return new ArrayList<>(result);
  }

  /**
   * Returns the exception types that both of two throws clauses permit: each type in either list
   * that is a subtype of some type in the other list. Unlike javac's Check.intersect, the result
   * contains a type even if it is a subtype of another type in the result, because each type labels
   * its own exceptional edge in a CFG. For example, if both lists are {@code [Exception,
   * IOException]}, then the result is {@code [Exception, IOException]}, not {@code [Exception]}.
   *
   * @param thrown1 the exception types of a throws clause
   * @param thrown2 the exception types of another throws clause
   * @param javacTypes the javac type utilities
   * @return the exception types that both {@code thrown1} and {@code thrown2} permit
   */
  private static com.sun.tools.javac.util.List<Type> intersectThrownTypes(
      com.sun.tools.javac.util.List<Type> thrown1,
      com.sun.tools.javac.util.List<Type> thrown2,
      com.sun.tools.javac.code.Types javacTypes) {
    List<Type> result = new ArrayList<>();
    for (Type t : thrown1) {
      if (isSubtypeOfAny(t, thrown2, javacTypes)) {
        addIfAbsent(t, result, javacTypes);
      }
    }
    for (Type t : thrown2) {
      if (isSubtypeOfAny(t, thrown1, javacTypes)) {
        addIfAbsent(t, result, javacTypes);
      }
    }
    return com.sun.tools.javac.util.List.from(result);
  }

  /**
   * Adds {@code t} to {@code types}, unless {@code types} already contains the same type.
   *
   * @param t an exception type
   * @param types exception types; side-effected by this method
   * @param javacTypes the javac type utilities
   */
  private static void addIfAbsent(
      Type t, List<Type> types, com.sun.tools.javac.code.Types javacTypes) {
    for (Type other : types) {
      if (javacTypes.isSameType(other, t)) {
        return;
      }
    }
    types.add(t);
  }

  /**
   * Returns true if {@code t} is a subtype of some type in {@code types}.
   *
   * @param t a type
   * @param types types
   * @param javacTypes the javac type utilities
   * @return true if {@code t} is a subtype of some type in {@code types}
   */
  private static boolean isSubtypeOfAny(
      Type t, Iterable<Type> types, com.sun.tools.javac.code.Types javacTypes) {
    for (Type other : types) {
      if (javacTypes.isSubtype(t, other)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Resolves a call {@code receiver.methodName()}, as {@link #resolveNoArgumentCall} does.
   *
   * @param receiverType the type of the receiver expression
   * @param methodName the name of the method
   * @param env the processing environment
   * @param preferNonGeneric if true, choose among merged methods as {@link #resolveNoArgumentCall}
   *     does, preferring one that is not generic; if false, choose the one that javac chooses (see
   *     {@link #mergeAbstracts})
   * @return null if {@link #resolveNoArgumentCall} returns null. Otherwise, a list whose first
   *     element is the method that the call invokes. If javac merged several abstract methods to
   *     choose that one, the other elements are the other merged methods; otherwise, there are no
   *     other elements.
   */
  private static @Nullable List<MethodSymbol> resolveNoArgumentCallMethods(
      TypeMirror receiverType,
      String methodName,
      ProcessingEnvironment env,
      boolean preferNonGeneric) {
    List<MethodSymbol> candidates = resolveNoArgumentCallCandidates(receiverType, methodName, env);
    if (candidates == null || candidates.size() == 1) {
      return candidates;
    }
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(env));
    Type upperBound = (Type) TypesUtils.upperBoundForMemberLookup(receiverType);
    MethodSymbol merged = mergeAbstracts(candidates, upperBound, javacTypes, preferNonGeneric);
    if (merged == null) {
      return null;
    }
    List<MethodSymbol> methods = new ArrayList<>(candidates.size());
    methods.add(merged);
    for (MethodSymbol method : candidates) {
      if (!method.equals(merged)) {
        methods.add(method);
      }
    }
    return methods;
  }

  /**
   * Finds the methods that a call {@code receiver.methodName()} might invoke, as javac's
   * Resolve.findMethod and Resolve.mostSpecific do, before javac merges several abstract methods.
   *
   * @param receiverType the type of the receiver expression
   * @param methodName the name of the method
   * @param env the processing environment
   * @return null if the call invokes no method. Otherwise, a list containing the one method that
   *     takes precedence over the others, or else several methods, none of which takes precedence
   *     over another, in the order that javac stores them in a Resolve.AmbiguityError, which {@link
   *     #mergeAbstracts} chooses among.
   */
  private static @Nullable List<MethodSymbol> resolveNoArgumentCallCandidates(
      TypeMirror receiverType, String methodName, ProcessingEnvironment env) {
    TypeMirror upperBound = TypesUtils.upperBoundForMemberLookup(receiverType);
    if (upperBound.getKind() != TypeKind.DECLARED
        && upperBound.getKind() != TypeKind.INTERSECTION) {
      return null;
    }
    Context ctx = InternalUtils.getJavacContext(env);
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(ctx);
    Symbol.TypeSymbol origin = ((Type) upperBound).tsym;
    com.sun.tools.javac.util.Name name =
        com.sun.tools.javac.util.Names.instance(ctx).fromString(methodName);
    // Elements.getAllMembers would find the candidates, but in rare cases it crashes with a
    // Symbol$CompletionFailure exception.  See
    // https://github.com/typetools/checker-framework/issues/6396.  Searching the members of every
    // supertype avoids the crash.
    // `candidates` lists the methods in the order in which javac's Resolve.findMethod finds them,
    // which determines the result when several abstract methods are merged.  javac searches the
    // receiver's type and then its superclasses.  Meanwhile, it collects the interfaces that they
    // implement in two lists:  those that the types before the first concrete class implement, in
    // which it searches every interface, and those that the first concrete class and its
    // superclasses implement, in which it searches only interfaces that declare a default method.
    // It builds each list as `union(closure(itype), list)`, which orders the interfaces by rank
    // and name; if two distinct interfaces have the same rank and name, as two local interfaces
    // can, it keeps only the one in its first operand.  Finally, it searches the two lists in turn.
    // To avoid copying the accumulated list once per interface, this method collects the closures
    // and then computes the same unions by merging them pairwise; see unionOfClosures.
    List<MethodSymbol> candidates = new ArrayList<>();
    Set<Symbol.TypeSymbol> searched = new HashSet<>();
    List<com.sun.tools.javac.util.List<Type>> abstractOkClosures = new ArrayList<>();
    List<com.sun.tools.javac.util.List<Type>> defaultOkClosures = new ArrayList<>();
    boolean abstractOk = true;
    Set<Symbol.TypeSymbol> superclasses = new HashSet<>();
    Type t = (Type) upperBound;
    while (t.hasTag(TypeTag.CLASS) || t.hasTag(TypeTag.TYPEVAR)) {
      Symbol.TypeSymbol s = javacTypes.skipTypeVars(t, false).tsym;
      if (!superclasses.add(s)) {
        break;
      }
      addNoArgumentCandidates(s, name, origin, javacTypes, searched, candidates);
      if ((s.flags() & (Flags.ABSTRACT | Flags.INTERFACE | Flags.ENUM)) == 0) {
        abstractOk = false;
      }
      for (Type itype : javacTypes.interfaces(s.type)) {
        (abstractOk ? abstractOkClosures : defaultOkClosures).add(javacTypes.closure(itype));
      }
      t = javacTypes.supertype(s.type);
    }
    com.sun.tools.javac.util.List<Type> abstractOkInterfaces =
        unionOfClosures(abstractOkClosures, 0, abstractOkClosures.size(), javacTypes);
    com.sun.tools.javac.util.List<Type> defaultOkInterfaces =
        unionOfClosures(defaultOkClosures, 0, defaultOkClosures.size(), javacTypes);
    for (Type itype : abstractOkInterfaces) {
      if (itype.isInterface()) {
        addNoArgumentCandidates(itype.tsym, name, origin, javacTypes, searched, candidates);
      }
    }
    for (Type itype : defaultOkInterfaces) {
      if (itype.isInterface() && (itype.tsym.flags() & Flags.DEFAULT) != 0) {
        addNoArgumentCandidates(itype.tsym, name, origin, javacTypes, searched, candidates);
      }
    }

    // This loop mimics javac's Resolve.mostSpecific.  `result` is the best method so far.  If no
    // method is best, because two methods neither of which takes precedence over the other (such as
    // two abstract methods) have been found, then `result` is null and `ambiguous` contains the
    // methods, in the order that javac stores them in a Resolve.AmbiguityError: the most recently
    // found method first, except that the first two methods are in the order they were found.
    MethodSymbol result = null;
    List<MethodSymbol> ambiguous = new ArrayList<>();
    for (MethodSymbol method : candidates) {
      // A method that another candidate overrides is not a member of the receiver's type.  Without
      // this check, an overridden concrete method could take precedence over an abstract method
      // that overrides it.
      if (isOverriddenByAny(method, candidates, javacTypes)) {
        continue;
      }
      if (result == null && ambiguous.isEmpty()) {
        result = method;
      } else if (result != null) {
        if (takesPrecedenceInMethodResolution(method, result, (Type) upperBound, javacTypes)) {
          result = method;
        } else if (!takesPrecedenceInMethodResolution(
            result, method, (Type) upperBound, javacTypes)) {
          ambiguous.add(result);
          ambiguous.add(method);
          result = null;
        }
      } else {
        boolean takesPrecedenceOverAll = true;
        boolean allTakePrecedence = true;
        for (MethodSymbol other : ambiguous) {
          if (!takesPrecedenceInMethodResolution(method, other, (Type) upperBound, javacTypes)) {
            takesPrecedenceOverAll = false;
          }
          if (!takesPrecedenceInMethodResolution(other, method, (Type) upperBound, javacTypes)) {
            allTakePrecedence = false;
          }
        }
        if (takesPrecedenceOverAll) {
          result = method;
          ambiguous.clear();
        } else if (!allTakePrecedence) {
          ambiguous.add(0, method);
        }
      }
    }
    if (result != null) {
      return Collections.singletonList(result);
    }
    if (ambiguous.isEmpty()) {
      return null;
    }
    return ambiguous;
  }

  /**
   * Returns the list that javac's Resolve.findMethod builds from the closures {@code
   * closures[from..to)} of the interfaces it finds, which it combines in order as {@code
   * union(closures[to-1], ... union(closures[from+1], union(closures[from], nil)))}. When two
   * distinct types have the same rank and name, {@code union} keeps the one in its first operand,
   * so the result has the one in the closure with the greater index.
   *
   * <p>Each closure is sorted by javac's {@code TypeSymbol.precedes} and contains no two types that
   * tie in that order, and {@code union} merges two such lists. That merge is associative, so this
   * method merges the closures pairwise rather than one at a time. That way, it does not copy the
   * accumulated list once per closure.
   *
   * @param closures the closures of the interfaces, in the order in which javac finds them
   * @param from the index of the first closure to combine, inclusive
   * @param to the index of the last closure to combine, exclusive
   * @param javacTypes the javac type utilities
   * @return the union of {@code closures[from..to)}, as javac computes it
   */
  private static com.sun.tools.javac.util.List<Type> unionOfClosures(
      List<com.sun.tools.javac.util.List<Type>> closures,
      int from,
      int to,
      com.sun.tools.javac.code.Types javacTypes) {
    if (to - from == 0) {
      return com.sun.tools.javac.util.List.nil();
    }
    if (to - from == 1) {
      return closures.get(from);
    }
    int mid = (from + to) >>> 1;
    // The later closures form the first operand, which wins a tie.
    return javacTypes.union(
        unionOfClosures(closures, mid, to, javacTypes),
        unionOfClosures(closures, from, mid, javacTypes));
  }

  /**
   * Adds to {@code candidates} each method of {@code type} that a call {@code receiver.name()}
   * might invoke, where {@code receiver} is an expression whose type's class or interface is {@code
   * origin}. Does nothing if {@code searched} already contains {@code type}; otherwise adds {@code
   * type} to it.
   *
   * @param type a class or interface that {@code origin} is a subtype of
   * @param name the name of the method
   * @param origin the class or interface of the receiver's type
   * @param javacTypes the javac type utilities
   * @param searched the classes and interfaces whose methods have been added; side-effected
   * @param candidates the list to which to add the methods; side-effected
   */
  private static void addNoArgumentCandidates(
      Symbol.TypeSymbol type,
      com.sun.tools.javac.util.Name name,
      Symbol.TypeSymbol origin,
      com.sun.tools.javac.code.Types javacTypes,
      Set<Symbol.TypeSymbol> searched,
      List<MethodSymbol> candidates) {
    if (!searched.add(type)) {
      return;
    }
    for (Symbol member : type.members().getSymbolsByName(name)) {
      // A static or private method is not invoked through the receiver, and neither is a method
      // that the receiver's type does not inherit, such as a package-private method of a class in
      // another package.  A synthetic method, such as a bridge method, carries none of the
      // declaration annotations of the method that it forwards to.
      if (member instanceof MethodSymbol method
          && method.getParameters().isEmpty()
          && (method.flags() & (Flags.STATIC | Flags.PRIVATE | Flags.SYNTHETIC)) == 0
          && method.isInheritedIn(origin, javacTypes)) {
        candidates.add(method);
      }
    }
  }

  /**
   * Chooses among methods that javac's method resolution found to be ambiguous, as javac's
   * Resolve.AmbiguityError.mergeAbstracts and Types.mergeAbstracts do. The result is the first
   * method, in the reverse of the order of {@code ambiguous}, whose signature is a subsignature of
   * every other method's signature and whose return type (as a member of {@code site}) is a subtype
   * of the return type of every other method. If there is no such method, the result is the first
   * method whose signature is a subsignature of every other method's signature and that is
   * return-type-substitutable for every other method. Thus, of two abstract methods with the same
   * return type, the result is the one that javac found later.
   *
   * <p>javac also gives the chosen method a throws clause that is the intersection of the methods'
   * throws clauses. This method returns the chosen declaration, whose throws clause might be
   * larger; {@link #getThrownTypesOfNoArgumentCall} computes the intersection.
   *
   * <p>If {@code preferNonGeneric} is true, then, unlike javac, this method considers the methods
   * that are not generic before those that are. So, if a generic and a non-generic method both
   * qualify, the result is the non-generic one, even if javac chooses the generic one. Whether a
   * result exists does not depend on {@code preferNonGeneric}. The intersection of the throws
   * clauses does, so {@link #getThrownTypesOfNoArgumentCall} passes false.
   *
   * @param ambiguous abstract or default methods with the same signature, none of which takes
   *     precedence over another, in the order that javac stores them in a Resolve.AmbiguityError
   * @param site the upper bound of the receiver type, which inherits the methods; it might be
   *     uncaptured, as is {@code List<?>}
   * @param javacTypes the javac type utilities
   * @param preferNonGeneric if true, prefer a method that is not generic; if false, return the
   *     method that javac chooses
   * @return a method that JLS 15.12.2.5 permits javac to choose, or null if javac reports the call
   *     as ambiguous
   */
  private static @Nullable MethodSymbol mergeAbstracts(
      List<MethodSymbol> ambiguous,
      Type site,
      com.sun.tools.javac.code.Types javacTypes,
      boolean preferNonGeneric) {
    for (MethodSymbol method : ambiguous) {
      if (!isAbstract(method)) {
        // javac reports an ambiguity error.
        return null;
      }
    }
    // The receiver expression's type is captured, but `site` might not be, as for a type variable
    // whose bound is `List<?>`.  As a member of an uncaptured type, a method's return type
    // might be a wildcard, which is not a type.  Capturing here, rather than in the caller, avoids
    // creating capture variables in the common case that no merging is needed.
    Type capturedSite = javacTypes.capture(site);
    List<MethodSymbol> inOrder = new ArrayList<>(ambiguous);
    Collections.reverse(inOrder);
    // JLS 15.12.2.5 permits choosing any of the methods that have the most specific return type.
    // If requested, prefer one that is not generic:  the desugared call that uses the result has
    // no type arguments, and inferring them would require a path to the call, which does not
    // exist.  The sort is stable, so it otherwise keeps javac's order.
    if (preferNonGeneric) {
      inOrder.sort(Comparator.comparing((MethodSymbol m) -> !m.getTypeParameters().isEmpty()));
    }
    List<Type> methodTypes = new ArrayList<>(inOrder.size());
    for (MethodSymbol method : inOrder) {
      methodTypes.add(javacTypes.memberType(capturedSite, method));
    }
    // Like javac, choose a method whose signature is a subsignature of every other method's
    // signature (JLS 8.4.2) and whose return type is more specific.  First look for a return type
    // that is a subtype of every other return type.  If there is none, then look for a return type
    // that is return-type-substitutable for every other return type (JLS 8.4.5), which permits
    // unchecked conversion; for example, a raw `Iterator` is substitutable for `Iterator<String>`.
    for (boolean strict : new boolean[] {true, false}) {
      candidateLoop:
      for (int i = 0; i < inOrder.size(); i++) {
        Type methodTypeI = methodTypes.get(i);
        Type returnI = methodTypeI.getReturnType();
        for (int j = 0; j < inOrder.size(); j++) {
          if (i == j) {
            continue;
          }
          Type methodTypeJ = methodTypes.get(j);
          // A generic method's signature is not a subsignature of a non-generic method's
          // signature, so javac never chooses `<T extends Iterator<String>> T iterator()` over
          // `Iterator<String> iterator()`, even though `T` is a subtype of `Iterator<String>`.
          if (!javacTypes.isSubSignature(methodTypeI, methodTypeJ)) {
            continue candidateLoop;
          }
          boolean isMoreSpecific;
          if (strict) {
            // As javac does, express the return type of method j in terms of the type parameters
            // of method i, so that the return types of `<T> T value()` and `<U> U value()` are the
            // same.  For a method that is not generic, getTypeArguments() is empty, so this has no
            // effect.
            Type returnJ =
                javacTypes.subst(
                    methodTypeJ.getReturnType(),
                    methodTypeJ.getTypeArguments(),
                    methodTypeI.getTypeArguments());
            isMoreSpecific = javacTypes.isSubtype(returnI, returnJ);
          } else {
            isMoreSpecific = javacTypes.returnTypeSubstitutable(methodTypeI, methodTypeJ);
          }
          if (!isMoreSpecific) {
            continue candidateLoop;
          }
        }
        return inOrder.get(i);
      }
    }
    return null;
  }

  /**
   * Returns true if some method in {@code candidates} overrides {@code method}. A method of an
   * interface is not considered to override a method of a class (that is, of {@code Object}),
   * because a class inherits the method of {@code Object} rather than the interface method.
   *
   * @param method a method
   * @param candidates methods with the same signature as {@code method}
   * @param javacTypes the javac type utilities
   * @return true if some method in {@code candidates} overrides {@code method}
   */
  private static boolean isOverriddenByAny(
      MethodSymbol method,
      List<MethodSymbol> candidates,
      com.sun.tools.javac.code.Types javacTypes) {
    Symbol owner = method.owner;
    for (MethodSymbol other : candidates) {
      Symbol otherOwner = other.owner;
      if (otherOwner.equals(owner) || (otherOwner.isInterface() && !owner.isInterface())) {
        continue;
      }
      if (isSubClass(otherOwner, owner, javacTypes)
          && other.overrides(method, (Symbol.TypeSymbol) otherOwner, javacTypes, false)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if javac's method resolution, for the receiver type {@code site}, chooses {@code
   * m1} over {@code m2}. The two methods have the same signature. javac applies these rules in
   * order:
   *
   * <ol>
   *   <li>A method of a subtype takes precedence over a method of its supertype, except that a
   *       method of an interface does not take precedence over a method of {@code Object}.
   *   <li>If {@code site} is an interface, a method of an interface takes precedence over a method
   *       of {@code Object}, the only class among its supertypes.
   *   <li>A concrete method of a class takes precedence over a method of an interface, which the
   *       class does not inherit (JLS 8.4.8).
   *   <li>A concrete method takes precedence over an abstract method (JLS 15.12.2.5). A default
   *       method is not concrete for this rule, because {@link #isAbstract} returns true for it.
   * </ol>
   *
   * If no rule applies, as for two abstract methods or for an abstract method and a default method,
   * then neither method takes precedence over the other. javac then chooses among them as {@link
   * #mergeAbstracts} does, preferring the one with the most specific return type.
   *
   * @param m1 a method
   * @param m2 a method with the same signature as {@code m1}
   * @param site the upper bound of the receiver type, which inherits {@code m1} and {@code m2}
   * @param javacTypes the javac type utilities
   * @return true if {@code m1} takes precedence over {@code m2}
   */
  private static boolean takesPrecedenceInMethodResolution(
      MethodSymbol m1, MethodSymbol m2, Type site, com.sun.tools.javac.code.Types javacTypes) {
    Symbol owner1 = m1.owner;
    Symbol owner2 = m2.owner;
    if (owner1.equals(owner2)) {
      return false;
    }
    boolean isInterface1 = owner1.isInterface();
    boolean isInterface2 = owner2.isInterface();
    if (isInterface1 == isInterface2) {
      if (isSubClass(owner1, owner2, javacTypes)) {
        return true;
      }
      if (isSubClass(owner2, owner1, javacTypes)) {
        return false;
      }
    } else {
      if (site.tsym.isInterface()) {
        return isInterface1;
      }
      MethodSymbol classMethod = isInterface1 ? m2 : m1;
      MethodSymbol interfaceMethod = isInterface1 ? m1 : m2;
      if (!isAbstract(classMethod)
          || isSubClass(classMethod.owner, interfaceMethod.owner, javacTypes)) {
        return !isInterface1;
      }
    }
    // Of two concrete methods, neither of which overrides the other, neither takes precedence;
    // the call is ambiguous.  Of two abstract methods, neither takes precedence.
    return isAbstract(m2) && !isAbstract(m1);
  }

  /**
   * Returns true if {@code sub} is {@code sup} or a subclass or subinterface of it, as javac's
   * {@code Symbol.isSubClass} does. Unlike {@code Symbol.isSubClass}, which visits a superinterface
   * once for each path to it and so takes time exponential in the depth of a chain of interface
   * diamonds when the result is false, this method searches the closure of {@code sub}, which lists
   * each supertype once and which javac caches.
   *
   * @param sub a class or interface
   * @param sup a class or interface
   * @param javacTypes the javac type utilities
   * @return true if {@code sub} is {@code sup} or a subtype of it
   */
  private static boolean isSubClass(
      Symbol sub, Symbol sup, com.sun.tools.javac.code.Types javacTypes) {
    if (sub.equals(sup)) {
      return true;
    }
    for (Type supertype : javacTypes.closure(sub.type)) {
      if (supertype.tsym.equals(sup)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given method has javac's {@code ABSTRACT} flag. javac sets that flag on a
   * default method as well as on an abstract method, whether the method was read from source code
   * or from a class file, so this method returns true for a default method. That matches javac's
   * method resolution, which treats a default method like an abstract method when choosing among
   * methods with the same signature.
   *
   * @param method a method
   * @return true if {@code method} is abstract or is a default method
   */
  private static boolean isAbstract(MethodSymbol method) {
    return (method.flags() & Flags.ABSTRACT) != 0;
  }

  /**
   * Returns the methods that are overridden or implemented by a given method.
   *
   * @param m a method
   * @param types the type utilities
   * @return the methods that {@code m} overrides or implements
   */
  public static Set<? extends ExecutableElement> getOverriddenMethods(
      ExecutableElement m, Types types) {
    JavacTypes t = (JavacTypes) types;
    return t.getOverriddenMethods(m);
  }

  /**
   * Returns true if the two elements are in the same class. The two elements should be class
   * members, such as methods or fields.
   *
   * @param e1 an element
   * @param e2 an element
   * @return true if the two elements are in the same class
   */
  public static boolean inSameClass(Element e1, Element e2) {
    return e1.getEnclosingElement().equals(e2.getEnclosingElement());
  }

  /**
   * Calls getKind() on the given Element, but returns CLASS if the ElementKind is RECORD. This is
   * needed because the Checker Framework runs on JDKs before the RECORD item was added, so RECORD
   * can't be used in case statements, and usually we want to treat them the same as classes.
   *
   * @param elt the element to get the kind for
   * @return the kind of the element, but CLASS if the kind was RECORD
   * @deprecated Use {@link ElementKind#RECORD}
   */
  @Deprecated(forRemoval = true, since = "4.0.0")
  public static ElementKind getKindRecordAsClass(Element elt) {
    ElementKind kind = elt.getKind();
    if (kind == ElementKind.RECORD) {
      kind = ElementKind.CLASS;
    }
    return kind;
  }

  /**
   * Calls getRecordComponents on the given TypeElement. Uses reflection because this method is not
   * available before JDK 16. On earlier JDKs, which don't support records anyway, an exception is
   * thrown.
   *
   * @param element the type element to call getRecordComponents on
   * @return the return value of calling getRecordComponents, or empty list if the method is not
   *     available
   * @deprecated use {@link TypeElement#getRecordComponents}
   */
  @Deprecated(forRemoval = true, since = "4.0.0")
  @SuppressWarnings("unchecked")
  public static List<? extends Element> getRecordComponents(TypeElement element) {
    return element.getRecordComponents();
  }

  /**
   * Returns true if the given element is a compact canonical record constructor.
   *
   * @param elt the element to check
   * @return true if the element is a compact canonical constructor of a record
   */
  public static boolean isCompactCanonicalRecordConstructor(Element elt) {
    return elt.getKind() == ElementKind.CONSTRUCTOR
        && (((Symbol) elt).flags() & Flags.COMPACT_RECORD_CONSTRUCTOR) != 0;
  }

  /**
   * Returns true iff the given element is a resource variable.
   *
   * @param elt an element; might be null, in which case this method always returns false
   * @return true iff the given element represents a resource variable
   */
  public static boolean isResourceVariable(@Nullable Element elt) {
    return elt != null && elt.getKind() == ElementKind.RESOURCE_VARIABLE;
  }

  /**
   * Returns true if the given element is a getter method. A getter method is an instance method
   * with no formal parameters, whose name starts with "get", "is", "not", or "has" followed by an
   * upper-case letter.
   *
   * @param methodElt a method
   * @return true if the given element is a getter method
   */
  public static boolean isGetter(@Nullable ExecutableElement methodElt) {
    if (methodElt == null) {
      return false;
    }
    if (isStatic(methodElt)) {
      return false;
    }
    if (!methodElt.getParameters().isEmpty()) {
      return false;
    }

    // I could check that the method has a non-void return type,
    // and that methods with prefix "is", "has", and "not" return boolean.

    // Constructors and initializers don't have a name starting with a character.
    String name = methodElt.getSimpleName().toString();
    // I expect this code is more efficient than use of a regular expression.
    boolean nameOk =
        nameStartsWith(name, "get")
            || nameStartsWith(name, "is")
            || nameStartsWith(name, "not")
            || nameStartsWith(name, "has");

    if (!nameOk) {
      return false;
    }

    return true;
  }

  /**
   * Returns true if the name starts with the given prefix, followed by an upper-case letter.
   *
   * @param name a name
   * @param prefix a prefix
   * @return true if the name starts with the given prefix, followed by an upper-case letter
   */
  private static boolean nameStartsWith(String name, String prefix) {
    return name.startsWith(prefix)
        && name.length() > prefix.length()
        && Character.isUpperCase(name.charAt(prefix.length()));
  }
}
