package org.checkerframework.dataflow.expression;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.SimpleTreeVisitor;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Symbol.PackageSymbol;
import com.sun.tools.javac.code.Symbol.VarSymbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Type.ArrayType;
import com.sun.tools.javac.code.Type.ClassType;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.util.Warner;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.checker.formatter.qual.ConversionCategory;
import org.checkerframework.checker.formatter.qual.Format;
import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.JavaExpressionParseException.JavaExpressionParseExceptionUnchecked;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.InternalUtils;
import org.checkerframework.javacutil.Resolver;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.checkerframework.javacutil.trees.TreeBuilder;
import org.plumelib.javacparse.JavacParse;
import org.plumelib.util.CollectionsP;

/**
 * A visitor class that converts a javac {@link ExpressionTree} to a {@link JavaExpression}. This
 * class does not viewpoint-adapt the expression.
 */
final class ExpressionTreeToJavaExpressionVisitor extends SimpleTreeVisitor<JavaExpression, Void> {

  /** How to format warnings about use of formal parameter name. */
  public static final @Format({ConversionCategory.INT, ConversionCategory.GENERAL}) String
      FORMAL_PARAM_NAME_STRING = "Use \"#%d\" rather than \"%s\"";

  /** Binary operations that return {@code boolean}. */
  private static final Set<Tree.Kind> COMPARISON_OPERATORS =
      EnumSet.of(
          Tree.Kind.EQUAL_TO,
          Tree.Kind.NOT_EQUAL_TO,
          Tree.Kind.LESS_THAN,
          Tree.Kind.LESS_THAN_EQUAL,
          Tree.Kind.GREATER_THAN,
          Tree.Kind.GREATER_THAN_EQUAL);

  /** The shift operators. */
  private static final Set<Tree.Kind> SHIFT_OPERATORS =
      EnumSet.of(Tree.Kind.LEFT_SHIFT, Tree.Kind.RIGHT_SHIFT, Tree.Kind.UNSIGNED_RIGHT_SHIFT);

  /** The processing environment. */
  private final ProcessingEnvironment env;

  /** The type utilities. */
  private final Types types;

  /** The javac type utilities, which can test whether a cast is legal. */
  private final com.sun.tools.javac.code.Types javacTypes;

  /** The resolver. Computed from the environment, but lazily initialized. */
  private @MonotonicNonNull Resolver resolver = null;

  /** The java.lang.String type. */
  private final TypeMirror stringTypeMirror;

  /** The primitive boolean type. */
  private final TypeMirror booleanTypeMirror;

  /**
   * The underlying javac API used to convert from Strings to Elements requires a tree path even
   * when the information could be deduced from elements alone. So use the path to the current
   * CompilationUnit.
   */
  private final TreePath pathToCompilationUnit;

  /** If non-null, the expression is parsed as if it were written at this location. */
  private final @Nullable TreePath localVarPath;

  /** The enclosing type. Used to look up unqualified method, field, and class names. */
  private final TypeMirror enclosingType;

  /**
   * The expression to use for "this". If {@code null}, a parse error will be thrown if "this"
   * appears in the expression. Not relevant to qualified "SomeClass.this" or
   * "package.SomeClass.this".
   */
  private final @Nullable ThisReference thisReference;

  /**
   * For each formal parameter, the expression to which to parse it. For example, the second (index
   * 1) element of the list is what "#2" parses to. If this field is {@code null}, a parse error
   * will be thrown if "#2" appears in the expression.
   */
  private final @Nullable List<FormalParameter> parameters;

  /**
   * Creates a new ExpressionTreeToJavaExpressionVisitor.
   *
   * @param enclosingType type of the class that encloses the JavaExpression
   * @param thisReference a JavaExpression to which to parse "this", or null if "this" should not
   *     appear in the expression; not relevant to qualified "SomeClass.this" or
   *     "package.SomeClass.this"
   * @param parameters list of JavaExpressions to which to parse a formal parameter reference such
   *     as "#2", or null if parameters should not appear in the expression
   * @param localVarPath if non-null, the expression is parsed as if it were written at this
   *     location
   * @param pathToCompilationUnit required to use the underlying Javac API
   * @param env the processing environment
   */
  private ExpressionTreeToJavaExpressionVisitor(
      TypeMirror enclosingType,
      @Nullable ThisReference thisReference,
      @Nullable List<FormalParameter> parameters,
      @Nullable TreePath localVarPath,
      TreePath pathToCompilationUnit,
      ProcessingEnvironment env) {
    this.pathToCompilationUnit = pathToCompilationUnit;
    this.localVarPath = localVarPath;
    this.env = env;
    this.types = env.getTypeUtils();
    this.javacTypes = com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(env));
    this.stringTypeMirror = ElementUtils.getTypeElement(env, String.class).asType();
    this.booleanTypeMirror = types.getPrimitiveType(TypeKind.BOOLEAN);
    this.enclosingType = enclosingType;
    this.thisReference = thisReference;
    this.parameters = parameters;
  }

  /**
   * Converts a Javac {@link ExpressionTree} to a {@link JavaExpression}.
   *
   * @param exprTree the Javac {@link ExpressionTree} to convert
   * @param enclosingType type of the class that encloses the JavaExpression
   * @param thisReference a JavaExpression to which to parse "this", or null if "this" should not
   *     appear in the expression; not relevant to qualified "SomeClass.this" or
   *     "package.SomeClass.this"
   * @param parameters list of JavaExpressions to which to parse parameters, or null if parameters
   *     should not appear in the expression
   * @param localVarPath if non-null, the expression is parsed as if it were written at this
   *     location
   * @param pathToCompilationUnit required to use the underlying Javac API
   * @param env the processing environment
   * @return {@code exprTree} as a {@code JavaExpression}
   * @throws JavaExpressionParseException if {@code exprTree} cannot be converted to a {@code
   *     JavaExpression}
   */
  public static JavaExpression convert(
      ExpressionTree exprTree,
      TypeMirror enclosingType,
      @Nullable ThisReference thisReference,
      @Nullable List<FormalParameter> parameters,
      @Nullable TreePath localVarPath,
      TreePath pathToCompilationUnit,
      ProcessingEnvironment env)
      throws JavaExpressionParseException {
    try {
      return exprTree.accept(
          new ExpressionTreeToJavaExpressionVisitor(
              enclosingType, thisReference, parameters, localVarPath, pathToCompilationUnit, env),
          null);
    } catch (JavaExpressionParseExceptionUnchecked e) {
      // Convert unchecked to checked exception. Visitor methods can't throw checked
      // exceptions. They override the methods in the superclass, and a checked exception
      // would change the method signature.
      throw e.getCheckedException();
    }
  }

  /**
   * Initializes the {@code resolver} field if necessary. Does nothing on invocations after the
   * first.
   */
  @EnsuresNonNull("resolver")
  private void setResolverField() {
    if (resolver == null) {
      resolver = new Resolver(env);
    }
  }

  /**
   * If the expression is not supported, throws a {@link JavaExpressionParseExceptionUnchecked} by
   * default.
   */
  @Override
  public JavaExpression defaultAction(Tree treeNode, Void unused) {
    throw new JavaExpressionParseExceptionUnchecked(
        JavaExpressionParseException.construct(
            treeNode.toString(),
            "ExpressionTreeToJavaExpressionVisitor has no override for "
                + treeNode.getClass().getSimpleName()));
  }

  @Override
  public JavaExpression visitLiteral(LiteralTree exprTree, Void unused) {
    Object value = exprTree.getValue();

    TypeMirror type;
    if (value == null) {
      type = types.getNullType();
    } else if (value instanceof Integer) {
      type = types.getPrimitiveType(TypeKind.INT);
    } else if (value instanceof Boolean) {
      type = types.getPrimitiveType(TypeKind.BOOLEAN);
    } else if (value instanceof Long) {
      type = types.getPrimitiveType(TypeKind.LONG);
    } else if (value instanceof Double) {
      type = types.getPrimitiveType(TypeKind.DOUBLE);
    } else if (value instanceof Float) {
      type = types.getPrimitiveType(TypeKind.FLOAT);
    } else if (value instanceof Character) {
      type = types.getPrimitiveType(TypeKind.CHAR);
    } else if (value instanceof String) {
      type = this.stringTypeMirror;
    } else {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              value.toString(), "Unsupported literal type: " + value.getClass()));
    }

    return new ValueLiteral(type, value);
  }

  @Override
  public JavaExpression visitParenthesized(ParenthesizedTree exprTree, Void unused) {
    return exprTree.getExpression().accept(this, null);
  }

  @Override
  public JavaExpression visitArrayAccess(ArrayAccessTree exprTree, Void unused) {
    JavaExpression array = exprTree.getExpression().accept(this, null);
    TypeMirror arrayType = array.getType();
    if (arrayType.getKind() != TypeKind.ARRAY) {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              exprTree.toString(),
              String.format(
                  "expected an array, found %s of type %s [%s]",
                  array, arrayType, arrayType.getKind())));
    }
    TypeMirror componentType = ((ArrayType) arrayType).getComponentType();

    JavaExpression index = exprTree.getIndex().accept(this, null);

    return new ArrayAccess(componentType, array, index);
  }

  // `idTree` is an identifier with no dots in its name.
  @Override
  public JavaExpression visitIdentifier(IdentifierTree idTree, Void unused) {
    setResolverField();
    String idName = idTree.getName().toString();
    // this and super logic
    if (idName.equals("this") || idName.equals("super")) {
      if (thisReference == null) {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                idName, "\"" + idName + "\" is not allowed here"));
      }
      if (idName.equals("this")) {
        return thisReference;
      } else {
        // super literal
        TypeMirror superclass = TypesUtils.getSuperclass(enclosingType, types);
        if (superclass == null) {
          throw new JavaExpressionParseExceptionUnchecked(
              JavaExpressionParseException.construct(
                  "super", enclosingType + " has no superclass"));
        }
        return new SuperReference(superclass);
      }
    }

    // Formal parameter, using "#2" syntax.
    JavaExpression parameter = parseAsParameter(idName);
    if (parameter != null) {
      return parameter;
    }

    // Local variable or parameter.
    // Attempt to match a local variable within the scope of the
    // given path before attempting to match a field.
    if (localVarPath != null) {
      VariableElement varElem = resolver.findLocalVariableOrParameter(idName, localVarPath);
      if (varElem != null) {
        return new LocalVariable(varElem);
      }
    }

    // Field access
    JavaExpression fieldAccessReceiver;
    if (thisReference != null) {
      fieldAccessReceiver = thisReference;
    } else {
      fieldAccessReceiver = new ClassName(enclosingType);
    }
    FieldAccess fieldAccess = getIdentifierAsFieldAccess(fieldAccessReceiver, idName);
    if (fieldAccess != null) {
      return fieldAccess;
    }

    // Class name
    if (localVarPath != null) {
      Element classElem = resolver.findClass(idName, localVarPath);
      TypeMirror classType = ElementUtils.getType(classElem);
      if (classType != null) {
        return new ClassName(classType);
      }
    }
    ClassName classType = getIdentifierAsUnqualifiedClassName(idName);
    if (classType != null) {
      return classType;
    }

    // Err if a formal parameter name is used, instead of the "#2" syntax.
    if (parameters != null) {
      for (int i = 0; i < parameters.size(); i++) {
        Element varElt = parameters.get(i).getElement();
        if (varElt.getSimpleName().contentEquals(idName)) {
          throw new JavaExpressionParseExceptionUnchecked(
              JavaExpressionParseException.construct(
                  idName, String.format(FORMAL_PARAM_NAME_STRING, i + 1, idName)));
        }
      }
    }

    throw new JavaExpressionParseExceptionUnchecked(
        JavaExpressionParseException.construct(idName, "identifier not found"));
  }

  /**
   * If {@code s} is a parameter expressed using the "_param_NN" syntax, then returns a
   * JavaExpression for the given parameter; that is, returns an element of {@code parameters}.
   * Otherwise, returns {@code null}.
   *
   * <p>The user writes formal parameters like "#2", which is not a legal Java identifier. The
   * Checker Framework converts that string to "_param_2" before passing it to the Java parser.
   *
   * @param s a String that might be a parameter in the "_param_NN" syntax
   * @return the JavaExpression for the given parameter or {@code null} if {@code s} is not a
   *     parameter
   */
  private @Nullable JavaExpression parseAsParameter(String s) {
    if (!s.startsWith(JavaExpressionParseUtil.PARAMETER_PREFIX)) {
      return null;
    }

    int idx = Integer.parseInt(s.substring(JavaExpressionParseUtil.PARAMETER_PREFIX_LENGTH));
    if (idx == 0) {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              "#0", "Use \"this\" for the receiver or \"#1\" for the first formal parameter"));
    }

    if (parameters == null) {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(s, "no parameters found"));
    }

    if (idx > parameters.size()) {
      @SuppressWarnings("compilermessages:argument") // defined in the framework project
      JavaExpressionParseException jepe =
          new JavaExpressionParseException(
              "flowexpr.parse.index.too.big",
              Integer.toString(idx),
              Integer.toString(parameters.size()));
      throw new JavaExpressionParseExceptionUnchecked(jepe);
    }
    return parameters.get(idx - 1);
  }

  @Override
  public JavaExpression visitPrimitiveType(PrimitiveTypeTree node, Void unused) {
    TypeKind typeKind = node.getPrimitiveTypeKind();
    if (typeKind == TypeKind.VOID) {
      return new ClassName(types.getNoType(typeKind));
    } else {
      return new ClassName(types.getPrimitiveType(typeKind));
    }
  }

  @Override
  public JavaExpression visitArrayType(ArrayTypeTree node, Void unused) {
    Tree elementTypeTree = node.getType();
    JavaExpression elementTypeJE = elementTypeTree.accept(this, null);
    if (elementTypeJE instanceof ClassName cn) {
      return new ClassName(types.getArrayType(cn.getType()));
    } else {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              node.toString(),
              "array element type is " + elementTypeJE.getClass().getSimpleName()));
    }
  }

  /**
   * If {@code identifier} is the simple class name of any inner class of {@code type}, returns the
   * {@link ClassName} for the inner class. If not, returns null. The inner class may be declared in
   * {@code type} or inherited from a supertype.
   *
   * @param type the type in which to search for {@code identifier}
   * @param identifier possible simple class name
   * @return the {@code ClassName} for {@code identifier}, or null if it is not a simple class name
   * @throws JavaExpressionParseExceptionUnchecked if {@code type} inherits multiple classes named
   *     {@code identifier}, so the name is ambiguous
   */
  /*package-private*/ @Nullable ClassName getIdentifierAsInnerClassName(
      TypeMirror type, String identifier) {
    if (type.getKind() != TypeKind.DECLARED) {
      return null;
    }

    Set<Element> memberClasses =
        findMemberClasses(((DeclaredType) type).asElement(), identifier, new HashMap<>());
    if (memberClasses.isEmpty()) {
      return null;
    }
    if (memberClasses.size() > 1) {
      // JLS 8.5:  it is an error to refer to an ambiguously inherited class by its simple name.
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              identifier,
              String.format(
                  "%s is ambiguous in %s, which inherits multiple classes of that name: %s",
                  identifier, type, memberClasses)));
    }
    return new ClassName(ElementUtils.getType(memberClasses.iterator().next()));
  }

  /**
   * Returns the member classes and interfaces of {@code outerClass} whose simple name is {@code
   * identifier}. A member is either declared in {@code outerClass} or inherited from a supertype. A
   * declared member hides all inherited ones (JLS 8.5). The result has multiple elements if {@code
   * outerClass} inherits different classes of the same name, in which case the name is ambiguous. A
   * class that is inherited via multiple paths appears only once in the result.
   *
   * @param outerClass the class or interface in which to search for {@code identifier}
   * @param identifier possible simple class name
   * @param cache maps each class or interface that has been searched for {@code identifier} to the
   *     result; is side-effected by this method. It ensures that this method searches each
   *     supertype only once, even if {@code outerClass} inherits from it via many paths.
   * @return the member classes and interfaces named {@code identifier}
   */
  private Set<Element> findMemberClasses(
      Element outerClass, String identifier, Map<Element, Set<Element>> cache) {
    Set<Element> cached = cache.get(outerClass);
    if (cached != null) {
      return cached;
    }
    Set<Element> result = new LinkedHashSet<>();
    Element declaredClass = findDeclaredMemberClass(outerClass, identifier);
    if (declaredClass != null) {
      result.add(declaredClass);
    } else {
      for (TypeMirror supertype : types.directSupertypes(outerClass.asType())) {
        if (supertype.getKind() != TypeKind.DECLARED) {
          continue;
        }
        Element superElement = ((DeclaredType) supertype).asElement();
        for (Element memberClass : findMemberClasses(superElement, identifier, cache)) {
          // For example, a private member class is not inherited.
          if (((Symbol) memberClass).isInheritedIn((Symbol) outerClass, javacTypes)) {
            result.add(memberClass);
          }
        }
      }
    }
    cache.put(outerClass, result);
    return result;
  }

  /**
   * Returns the class or interface named {@code identifier} that is declared in, not inherited by,
   * {@code outerClass}. Returns null if there is none.
   *
   * @param outerClass the class or interface in which to search for {@code identifier}
   * @param identifier possible simple class name
   * @return the class or interface named {@code identifier} that is declared in {@code outerClass},
   *     or null
   */
  private static @Nullable Element findDeclaredMemberClass(Element outerClass, String identifier) {
    for (Element memberElement : outerClass.getEnclosedElements()) {
      if ((memberElement.getKind().isClass() || memberElement.getKind().isInterface())
          && memberElement.getSimpleName().contentEquals(identifier)) {
        return memberElement;
      }
    }
    return null;
  }

  /**
   * Returns the type parameter of {@code typeElement} named {@code identifier}, or null if there is
   * none.
   *
   * @param typeElement a class or interface
   * @param identifier possible type parameter name
   * @return the type parameter of {@code typeElement} named {@code identifier}, or null
   */
  private static @Nullable TypeParameterElement findTypeParameter(
      TypeElement typeElement, String identifier) {
    for (TypeParameterElement typeParameter : typeElement.getTypeParameters()) {
      if (typeParameter.getSimpleName().contentEquals(identifier)) {
        return typeParameter;
      }
    }
    return null;
  }

  /**
   * Returns true if code in {@code typeElement} is in a static context with respect to the class
   * that encloses {@code typeElement}: {@code typeElement} is static, or it is a local or anonymous
   * class that is declared in a static method, a static initializer, or the initializer of a static
   * field.
   *
   * @param typeElement a class or interface
   * @return true if {@code typeElement} has no enclosing instance of its enclosing class
   */
  private static boolean isDeclaredInStaticContext(TypeElement typeElement) {
    if (ElementUtils.isStatic(typeElement)) {
      return true;
    }
    // The owner of a local or anonymous class is a method, an initializer (which javac represents
    // as a method), or a variable.
    for (Symbol owner = ((Symbol) typeElement).owner;
        owner instanceof MethodSymbol || owner instanceof VarSymbol;
        owner = owner.owner) {
      if (owner.isStatic()) {
        return true;
      }
    }
    return false;
  }

  /**
   * If {@code identifier} is a class name or type parameter that can be referenced using only its
   * simple name within {@code enclosingType}, returns the {@link ClassName} for it. If not, returns
   * null.
   *
   * <p>{@code identifier} might be
   *
   * <ol>
   *   <li>the name of a type parameter of {@code enclosingType} or of an enclosing type of {@code
   *       enclosingType}. (This method does not look for type parameters of methods.)
   *   <li>the simple name of a class that is declared in or inherited by {@code enclosingType} or
   *       an enclosing type of {@code enclosingType}.
   *   <li>the simple name of {@code enclosingType} or of an enclosing type of {@code
   *       enclosingType}.
   *   <li>the simple name of a class in the java.lang package.
   *   <li>the simple name of a class in the unnamed package.
   * </ol>
   *
   * @param identifier possible class name
   * @return the {@code ClassName} for {@code identifier}, or null if it is not a class name
   * @throws JavaExpressionParseExceptionUnchecked if {@code identifier} is ambiguous, or is a type
   *     parameter that is used in a static context
   */
  /*package-private*/ @Nullable ClassName getIdentifierAsUnqualifiedClassName(String identifier) {
    // Is identifier a type parameter or an inner class of enclosingType or of any enclosing class
    // of enclosingType?
    TypeMirror searchType = enclosingType;
    // True if the expression is in a static context with respect to `searchType`.
    boolean isStaticContext = thisReference == null;
    while (searchType.getKind() == TypeKind.DECLARED) {
      DeclaredType searchDeclaredType = (DeclaredType) searchType;
      TypeElement searchElement = (TypeElement) searchDeclaredType.asElement();
      // A type parameter shadows an inherited member class, but a declared member class shadows a
      // type parameter.
      TypeParameterElement typeParameter = findTypeParameter(searchElement, identifier);
      if (typeParameter != null && findDeclaredMemberClass(searchElement, identifier) == null) {
        if (isStaticContext) {
          throw new JavaExpressionParseExceptionUnchecked(
              JavaExpressionParseException.construct(
                  identifier,
                  String.format(
                      "type parameter %s of %s cannot be referenced from a static context",
                      identifier, searchElement)));
        }
        return new ClassName(typeParameter.asType());
      }
      // Within a class, the name of a member class, even an inherited one, shadows the name of the
      // class itself.
      ClassName className = getIdentifierAsInnerClassName(searchType, identifier);
      if (className != null) {
        return className;
      }
      if (searchElement.getSimpleName().contentEquals(identifier)) {
        return new ClassName(searchType);
      }
      isStaticContext = isStaticContext || isDeclaredInStaticContext(searchElement);
      searchType = getTypeOfEnclosingClass(searchDeclaredType);
    }

    setResolverField();

    if (enclosingType.getKind() == TypeKind.DECLARED) {
      // Is identifier in the same package as this?
      PackageSymbol packageSymbol =
          (PackageSymbol) ElementUtils.enclosingPackage(((DeclaredType) enclosingType).asElement());
      ClassSymbol classSymbol =
          resolver.findClassInPackage(identifier, packageSymbol, pathToCompilationUnit);
      if (classSymbol != null) {
        return new ClassName(classSymbol.asType());
      }
    }
    // Is identifier a simple name for a class in java.lang?
    PackageSymbol packageSymbol = resolver.findPackage("java.lang", pathToCompilationUnit);
    if (packageSymbol == null) {
      throw new BugInCF("Can't find the java.lang package.");
    }
    ClassSymbol classSymbol =
        resolver.findClassInPackage(identifier, packageSymbol, pathToCompilationUnit);
    if (classSymbol != null) {
      return new ClassName(classSymbol.asType());
    }

    // Is identifier a class in the unnamed package?
    Element classElem = resolver.findClass(identifier, pathToCompilationUnit);
    if (classElem != null) {
      PackageElement pkg = ElementUtils.enclosingPackage(classElem);
      if (pkg != null && pkg.isUnnamed()) {
        TypeMirror classType = ElementUtils.getType(classElem);
        if (classType != null) {
          return new ClassName(classType);
        }
      }
    }

    return null;
  }

  /**
   * Returns the {@link FieldAccess} expression for the field with name {@code identifier} accessed
   * via {@code receiverExpr}. If no such field exists, then {@code null} is returned.
   *
   * @param receiverExpr the receiver of the field access; the expression used to access the field
   * @param identifier possibly a field name
   * @return a field access, or null if {@code identifier} is not a field that can be accessed via
   *     {@code receiverExpr}
   */
  /*package-private*/ @Nullable FieldAccess getIdentifierAsFieldAccess(
      JavaExpression receiverExpr, String identifier) {
    setResolverField();
    // Find the field element.
    TypeMirror enclosingTypeOfField = receiverExpr.getType();
    VariableElement fieldElem;
    if (identifier.equals("length") && enclosingTypeOfField.getKind() == TypeKind.ARRAY) {
      fieldElem = resolver.findField(identifier, enclosingTypeOfField, pathToCompilationUnit);
      if (fieldElem == null) {
        throw new BugInCF("length field not found for type %s", enclosingTypeOfField);
      }
    } else {
      fieldElem = null;
      // Search for field in each enclosing class.
      while (enclosingTypeOfField.getKind() == TypeKind.DECLARED) {
        fieldElem = resolver.findField(identifier, enclosingTypeOfField, pathToCompilationUnit);
        if (fieldElem != null) {
          break;
        }
        enclosingTypeOfField = getTypeOfEnclosingClass((DeclaredType) enclosingTypeOfField);
      }
      if (fieldElem == null) {
        // field not found.
        return null;
      }
      if (receiverExpr instanceof SuperReference
          && thisReference != null
          && thisReference.getType().getKind() == TypeKind.DECLARED) {
        Element thisFieldElem =
            resolver.findField(identifier, thisReference.getType(), pathToCompilationUnit);
        if (thisFieldElem == null) {
          receiverExpr = thisReference;
        }
      }
    }

    // `fieldElem` is now set.  Construct a FieldAccess expression.

    if (ElementUtils.isStatic(fieldElem)) {
      Element classElem = fieldElem.getEnclosingElement();
      JavaExpression staticClassReceiver = new ClassName(ElementUtils.getType(classElem));
      return new FieldAccess(staticClassReceiver, fieldElem);
    }

    // fieldElem is an instance field.

    if (receiverExpr instanceof ClassName) {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              identifier.toString(),
              "a non-static field "
                  + fieldElem.getSimpleName().toString()
                  + " cannot have a class name "
                  + receiverExpr
                  + " as a receiver."));
    }

    // There are two possibilities, captured by local variable fieldDeclaredInReceiverType:
    //  * true: it's an instance field declared in the type (or supertype) of receiverExpr.
    //  * false: it's an instance field declared in an enclosing type of receiverExpr.

    @SuppressWarnings({"interning:not.interned", "TypeEquals"}) // Checking for exact object
    boolean fieldDeclaredInReceiverType = enclosingTypeOfField == receiverExpr.getType();
    if (fieldDeclaredInReceiverType) {
      TypeMirror fieldType = ElementUtils.getType(fieldElem);
      return new FieldAccess(receiverExpr, fieldType, fieldElem);
    } else {
      if (!(receiverExpr instanceof ThisReference)) {
        String msg =
            String.format(
                "%s is declared in an outer type of the type of the receiver expression, %s.",
                identifier, receiverExpr);
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(identifier, msg));
      }
      TypeElement receiverTypeElement = TypesUtils.getTypeElement(receiverExpr.getType());
      if (receiverTypeElement == null || ElementUtils.isStatic(receiverTypeElement)) {
        String msg =
            String.format("%s is a non-static field declared in an outer type this.", identifier);
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(identifier, msg));
      }
      JavaExpression locationOfField = new ThisReference(enclosingTypeOfField);
      return new FieldAccess(locationOfField, fieldElem);
    }
  }

  @Override
  public JavaExpression visitMethodInvocation(MethodInvocationTree invocation, Void unused) {
    setResolverField();
    ExpressionTree methodSelect = invocation.getMethodSelect();

    // Resolve receiver type and method name.  (Receiver itself is resolved below.)
    JavaExpression receiverExprTmp; // null if not yet computed
    TypeMirror receiverType;
    String methodName;
    // True if the receiver is a class literal, like `Foo.class` in `Foo.class.getName()`.
    boolean isClassLiteralReceiver;
    if (methodSelect instanceof MemberSelectTree memberSelect) {
      // Method call with explicit receiver, like `obj.method()` or `Class.staticMethod()`.
      receiverExprTmp = memberSelect.getExpression().accept(this, null);
      isClassLiteralReceiver =
          TreeUtils.isClassLiteral(TreeUtils.withoutParens(memberSelect.getExpression()));
      // A class literal is a ClassName, but its value is a Class object, whose methods are those of
      // java.lang.Class rather than those of the named class.
      receiverType =
          isClassLiteralReceiver
              ? classLiteralType(receiverExprTmp.getType())
              : receiverExprTmp.getType();
      methodName = memberSelect.getIdentifier().toString();
    } else if (methodSelect instanceof IdentifierTree identifierTree) {
      // Static or instance method call with implicit receiver, like `method()`.
      methodName = identifierTree.getName().toString();
      receiverExprTmp = null;
      isClassLiteralReceiver = false;
      receiverType = enclosingType;
    } else {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              invocation.toString(), "unsupported method invocation syntax"));
    }

    // Convert argument expressions
    List<JavaExpression> arguments =
        CollectionsP.mapList(argument -> argument.accept(this, null), invocation.getArguments());

    // Resolve method
    ExecutableElement methodElement;
    try {
      methodElement =
          getMethodElement(methodName, receiverType, pathToCompilationUnit, arguments, resolver);
    } catch (JavaExpressionParseException e) {
      throw new JavaExpressionParseExceptionUnchecked(e);
    }

    // Box arguments if needed.
    for (int i = 0; i < arguments.size(); i++) {
      VariableElement parameter = methodElement.getParameters().get(i);
      TypeMirror parameterType = parameter.asType();
      JavaExpression argument = arguments.get(i);
      TypeMirror argumentType = argument.getType();

      if (TypesUtils.isBoxedPrimitive(parameterType) && TypesUtils.isPrimitive(argumentType)) {
        // Boxing is necessary.
        MethodSymbol valueOfMethod = TreeBuilder.getValueOfMethod(env, parameterType);
        JavaExpression boxedParam =
            new MethodCall(
                parameterType,
                valueOfMethod,
                new ClassName(parameterType),
                Collections.singletonList(argument));
        arguments.set(i, boxedParam);
      }
    }

    // The compiler will optimize out the redundant variable.
    boolean isStatic = ElementUtils.isStatic(methodElement);
    boolean isInstance = !isStatic;

    JavaExpression receiverExpr;

    if (methodSelect instanceof MemberSelectTree) {
      // Method call with explicit receiver, like `obj.method()` or `Class.staticMethod()`.
      assert receiverExprTmp != null : "@AssumeAssertion(nullness): established in `if` above";
      receiverExpr = receiverExprTmp;
      if (isInstance && receiverExpr instanceof ClassName && !isClassLiteralReceiver) {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                invocation.toString(),
                "Use a value, not a class name, as the receiver when calling an instance"
                    + " method"));
      } else if (isStatic && (isClassLiteralReceiver || !(receiverExpr instanceof ClassName))) {
        // TODO: Should we instead issue an error "Use a class name, not a value, as the receiver
        // when calling a static method"?
        receiverExpr = new ClassName(receiverType);
      }
    } else if (methodSelect instanceof IdentifierTree) {
      // Static or instance method call with implicit receiver, like `method()`.
      if (isInstance) {
        if (thisReference == null) {
          throw new JavaExpressionParseExceptionUnchecked(
              JavaExpressionParseException.construct(
                  invocation.toString(),
                  "an instance method cannot be called without a receiver in a static context"));
        }
        receiverExpr = thisReference;
      } else {
        Element classElem = methodElement.getEnclosingElement();
        receiverExpr = new ClassName(ElementUtils.getType(classElem));
      }
      receiverType = receiverExpr.getType();
    } else {
      throw new BugInCF("this can't happen");
    }

    if (isInstance && receiverExpr instanceof ThisReference) {
      // The method might be a member of an enclosing class, in which case the receiver is an
      // enclosing instance.
      TypeMirror typeWithMethod = innermostTypeWithMethod(methodElement, receiverType);
      if (typeWithMethod != null && !types.isSameType(typeWithMethod, receiverType)) {
        receiverExpr = new ThisReference(typeWithMethod);
        receiverType = typeWithMethod;
      }
    }

    TypeMirror returnType;
    if (isInstance) {
      returnType = TypesUtils.substituteMethodReturnType(methodElement, receiverType, env);
    } else {
      returnType = ElementUtils.getType(methodElement);
    }

    return new MethodCall(returnType, methodElement, receiverExpr, arguments);
  }

  /**
   * Returns the innermost type, among {@code type} and the classes that enclose it, that declares
   * or inherits the given method.
   *
   * @param method an instance method
   * @param type the type in which to start the search
   * @return the innermost type that declares or inherits {@code method}, or null if there is none
   */
  private @Nullable TypeMirror innermostTypeWithMethod(ExecutableElement method, TypeMirror type) {
    TypeMirror declaringType = method.getEnclosingElement().asType();
    TypeMirror searchType = type;
    while (searchType.getKind() == TypeKind.DECLARED) {
      if (TypesUtils.isErasedSubtype(searchType, declaringType, types)) {
        return searchType;
      }
      searchType = getTypeOfEnclosingClass((DeclaredType) searchType);
    }
    return null;
  }

  /**
   * Returns the type of the class literal for the given type, such as {@code Class<String>} for
   * {@code String.class} and {@code Class<Integer>} for {@code int.class}.
   *
   * @param type a type that a class literal names, such as {@code String} in {@code String.class}
   * @return the type of the class literal for the type
   */
  private TypeMirror classLiteralType(TypeMirror type) {
    TypeMirror typeArgument;
    if (type.getKind().isPrimitive()) {
      typeArgument = types.boxedClass((PrimitiveType) type).asType();
    } else if (type.getKind() == TypeKind.VOID) {
      typeArgument = ElementUtils.getTypeElement(env, Void.class).asType();
    } else {
      typeArgument = types.erasure(type);
    }
    return types.getDeclaredType(ElementUtils.getTypeElement(env, Class.class), typeArgument);
  }

  /**
   * Returns the ExecutableElement for a method, or throws an exception.
   *
   * <p>This method takes into account autoboxing.
   *
   * @param methodName the method name
   * @param receiverType the receiver type
   * @param pathToCompilationUnit the path to the compilation unit
   * @param arguments the arguments
   * @param resolver the resolver
   * @return the ExecutableElement for a method, or throws an exception
   * @throws JavaExpressionParseException if the string cannot be parsed as a method name
   */
  private ExecutableElement getMethodElement(
      String methodName,
      TypeMirror receiverType,
      TreePath pathToCompilationUnit,
      List<JavaExpression> arguments,
      Resolver resolver)
      throws JavaExpressionParseException {

    List<TypeMirror> argumentTypes = CollectionsP.mapList(JavaExpression::getType, arguments);

    if (receiverType.getKind() == TypeKind.ARRAY) {
      ExecutableElement element =
          resolver.findMethod(methodName, receiverType, pathToCompilationUnit, argumentTypes);
      if (element == null) {
        throw JavaExpressionParseException.construct(methodName, "no such method");
      }
      return element;
    }

    // Search for method in each enclosing class.
    while (receiverType.getKind() == TypeKind.DECLARED) {
      ExecutableElement element =
          resolver.findMethod(methodName, receiverType, pathToCompilationUnit, argumentTypes);
      if (element != null) {
        return element;
      }
      receiverType = getTypeOfEnclosingClass((DeclaredType) receiverType);
    }

    // Method not found.
    throw JavaExpressionParseException.construct(methodName, "no such method");
  }

  // `exprTree` should be a field access, a fully qualified class name, or a class name qualified
  // with another class name (e.g. {@code OuterClass.InnerClass}).  It can also end with ".class"
  // or ".this".  If the expression refers
  // to a class that is not available to the resolver (the class wasn't passed to javac on
  // the command line), then `exprTree` can be "outerpackage.innerpackage", which will lead
  // to a confusing error message.
  @Override
  public JavaExpression visitMemberSelect(MemberSelectTree exprTree, Void unused) {
    setResolverField();

    Tree scope = exprTree.getExpression();
    String name = exprTree.getIdentifier().toString();

    // Handle class literal (e.g., SomeClass.class or pkg.pkg2.OuterClass.InnerClass.class).
    if (name.equals("class")) {
      JavaExpression className = scope.accept(this, null);
      if (className instanceof ClassName) {
        TypeMirror elementType = className.getType();
        while (elementType instanceof ArrayType arrayType) {
          elementType = arrayType.getComponentType();
        }
        if (elementType.getKind() == TypeKind.TYPEVAR) {
          // JLS 15.8.2:  a class literal cannot name a type variable or an array of them.
          throw new JavaExpressionParseExceptionUnchecked(
              JavaExpressionParseException.construct(
                  exprTree.toString(),
                  "a class literal cannot use the type variable " + elementType));
        }
        return className;
      } else {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(),
                "\".class\" preceded by " + className.getClass().getSimpleName()));
      }
    }

    // Handle outer "this" (e.g., Foo.this).
    if (name.equals("this")) {
      JavaExpression className = scope.accept(this, null);
      if (className instanceof ClassName) {
        return new ThisReference(className.getType());
      } else {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(),
                "\".this\" preceded by " + className.getClass().getSimpleName()));
      }
    }

    // Handle interface-qualified super (e.g., I.super), which denotes the current object, as
    // unqualified super does.  `SuperReference.toString()` prints it this way.  A class-qualified
    // super, such as Outer.super, might denote an enclosing instance and is not supported.
    if (name.equals("super")) {
      TypeMirror qualifierType = referenceTypeNamedBy(scope);
      if (qualifierType == null || !JavaExpression.isInterfaceType(qualifierType)) {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(), "\".super\" is supported only after an interface name"));
      }
      if (thisReference == null) {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(), "\"super\" is not allowed here"));
      }
      // `qualifierType` is a raw type.  Use the supertype of the enclosing type, such as `I<Box>`
      // for `class C implements I<Box>`, so that the type of a member of `I.super` is not erased
      // and does not mention the type parameters of `I`.
      TypeMirror implementedType = TypesUtils.asSuper(enclosingType, qualifierType, env);
      if (implementedType == null) {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(), enclosingType + " does not implement " + qualifierType));
      }
      return new SuperReference(implementedType);
    }

    // Check if the expression refers to a fully-qualified non-nested class name.
    PackageSymbol packageSymbol = resolver.findPackage(scope.toString(), pathToCompilationUnit);
    if (packageSymbol != null) {
      ClassSymbol classSymbol =
          resolver.findClassInPackage(name, packageSymbol, pathToCompilationUnit);
      if (classSymbol != null) {
        return new ClassName(classSymbol.asType());
      }
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              exprTree.toString(),
              "could not find class " + name + " in package " + scope.toString()));
    }

    // Otherwise treat as field access or inner class.
    JavaExpression receiver = scope.accept(this, null);

    // Try as a field.
    FieldAccess fieldAccess = getIdentifierAsFieldAccess(receiver, name);
    if (fieldAccess != null) {
      return fieldAccess;
    }

    // Try as an inner class.
    ClassName innerClass = getIdentifierAsInnerClassName(receiver.getType(), name);
    if (innerClass != null) {
      return innerClass;
    }

    // Nothing matched.
    throw new JavaExpressionParseExceptionUnchecked(
        JavaExpressionParseException.construct(
            name, String.format("field or class %s not found in %s", name, receiver)));
  }

  @Override
  public JavaExpression visitNewArray(NewArrayTree exprTree, Void unused) {
    Tree elementTypeTree = exprTree.getType();
    if (elementTypeTree == null) {
      // `exprTree` is a nested array initializer, such as `{1}` in `new int[][] {{1}}`.
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              exprTree.toString(), "a nested array initializer is not supported"));
    }
    List<@Nullable JavaExpression> dimensions = new ArrayList<>();
    for (ExpressionTree dim : exprTree.getDimensions()) {
      dimensions.add(dim == null ? null : dim.accept(this, null));
    }
    if (dimensions.isEmpty()) {
      dimensions.add(null);
    }
    List<JavaExpression> initializers = new ArrayList<>();
    if (exprTree.getInitializers() != null) {
      for (ExpressionTree init : exprTree.getInitializers()) {
        initializers.add(init.accept(this, null));
      }
    }
    TypeMirror arrayType = convertTreeToTypeMirror((JCTree) elementTypeTree);
    if (arrayType == null) {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(elementTypeTree.toString(), "type not parsable"));
    }
    for (int i = 0; i < dimensions.size(); i++) {
      arrayType = TypesUtils.createArrayType(arrayType, env.getTypeUtils());
    }
    return new ArrayCreation(arrayType, dimensions, initializers);
  }

  // Converts a cast of the literal `null` to a reference type into the literal `null` of that type,
  // which `ValueLiteral.toString()` prints as such a cast.  Keeping the cast type distinguishes,
  // for example, `lookup((Object) null)` from `lookup((String) null)`.  There is no
  // `JavaExpression` for any other cast, so this method throws an exception for it.
  @Override
  public JavaExpression visitTypeCast(TypeCastTree exprTree, Void unused) {
    JavaExpression operand = exprTree.getExpression().accept(this, null);
    if (operand instanceof ValueLiteral literal && literal.getValue() == null) {
      // The cast type is looked up as a type, not visited as an expression.  For example, in a
      // class that has a field named `String`, `(String) null` is still a cast to a class.
      TypeMirror castType = referenceTypeNamedBy(exprTree.getType());
      if (castType != null) {
        // The cast to Object selects the `ValueLiteral(TypeMirror, Object)` constructor.
        return new ValueLiteral(castType, (Object) null);
      }
    }
    return defaultAction(exprTree, unused);
  }

  /**
   * Returns the reference type that {@code typeTree} names, or null if it names none that this
   * method can determine. Unlike visiting {@code typeTree} as an expression, this method looks up
   * each name only as the name of a type or package (JLS 6.5.1), so a variable that has the same
   * name as a type does not obscure the type. For example, {@code String} in {@code (String) null}
   * names a type even in a class that has a field named {@code String}. A name that is written
   * without type arguments yields the type that {@link #typeOfBareName} returns; for example, the
   * bare name of a generic class yields its raw type. This method does not handle wildcards, and it
   * handles type variables of a method only if {@link #localVarPath} is non-null.
   *
   * @param typeTree a tree that is used as a type, such as the type of a cast
   * @return the reference type that {@code typeTree} names, or null
   * @throws JavaExpressionParseExceptionUnchecked if a name in {@code typeTree} is ambiguous, or is
   *     a type parameter that is used in a static context
   */
  private @Nullable TypeMirror referenceTypeNamedBy(Tree typeTree) {
    setResolverField();
    switch (typeTree.getKind()) {
      case IDENTIFIER -> {
        String name = ((IdentifierTree) typeTree).getName().toString();
        if (localVarPath != null) {
          Element classElem = resolver.findClass(name, localVarPath);
          // If no type is found, `classElem` is javac's error symbol.
          if (ElementUtils.isTypeDeclaration(classElem)) {
            return typeOfBareName(classElem.asType(), enclosingType);
          }
        }
        ClassName className = getIdentifierAsUnqualifiedClassName(name);
        return className == null ? null : typeOfBareName(className.getType(), enclosingType);
      }
      case MEMBER_SELECT -> {
        MemberSelectTree memberSelect = (MemberSelectTree) typeTree;
        Tree scope = memberSelect.getExpression();
        String name = memberSelect.getIdentifier().toString();
        // The qualifier is a type if a type of that name is in scope, and a package otherwise
        // (JLS 6.5.5.2).
        TypeMirror outerType = referenceTypeNamedBy(scope);
        if (outerType != null) {
          ClassName innerClass = getIdentifierAsInnerClassName(outerType, name);
          return innerClass == null ? null : typeOfBareName(innerClass.getType(), outerType);
        }
        PackageSymbol packageSymbol = resolver.findPackage(scope.toString(), pathToCompilationUnit);
        if (packageSymbol == null) {
          return null;
        }
        ClassSymbol classSymbol =
            resolver.findClassInPackage(name, packageSymbol, pathToCompilationUnit);
        return classSymbol == null ? null : types.erasure(classSymbol.asType());
      }
      case ARRAY_TYPE -> {
        Tree componentTree = ((ArrayTypeTree) typeTree).getType();
        TypeMirror componentType;
        if (componentTree instanceof PrimitiveTypeTree primitiveTypeTree) {
          componentType = types.getPrimitiveType(primitiveTypeTree.getPrimitiveTypeKind());
        } else {
          componentType = referenceTypeNamedBy(componentTree);
        }
        return componentType == null ? null : types.getArrayType(componentType);
      }
      case PARAMETERIZED_TYPE -> {
        ParameterizedTypeTree parameterized = (ParameterizedTypeTree) typeTree;
        TypeMirror rawType = referenceTypeNamedBy(parameterized.getType());
        if (rawType == null || rawType.getKind() != TypeKind.DECLARED) {
          return null;
        }
        List<? extends Tree> typeArgumentTrees = parameterized.getTypeArguments();
        TypeMirror[] typeArguments = new TypeMirror[typeArgumentTrees.size()];
        for (int i = 0; i < typeArguments.length; i++) {
          TypeMirror typeArgument = referenceTypeNamedBy(typeArgumentTrees.get(i));
          if (typeArgument == null) {
            return null;
          }
          typeArguments[i] = typeArgument;
        }
        TypeElement typeElement = (TypeElement) ((DeclaredType) rawType).asElement();
        if (typeElement.getTypeParameters().size() != typeArguments.length) {
          return null;
        }
        TypeMirror declaredEnclosingType = ((DeclaredType) typeElement.asType()).getEnclosingType();
        if (!((Type) declaredEnclosingType).isParameterized()) {
          return types.getDeclaredType(typeElement, typeArguments);
        }
        // `typeElement` is an inner (non-static) class of a generic class.  `getDeclaredType`
        // throws an exception unless it is passed the parameterized enclosing type.
        DeclaredType enclosingTypeUse =
            enclosingTypeOfInnerClass(parameterized.getType(), declaredEnclosingType);
        return enclosingTypeUse == null
            ? null
            : types.getDeclaredType(enclosingTypeUse, typeElement, typeArguments);
      }
      case ANNOTATED_TYPE -> {
        return referenceTypeNamedBy(((AnnotatedTypeTree) typeTree).getUnderlyingType());
      }
      default -> {
        return null;
      }
    }
  }

  /**
   * Returns the parameterized type that encloses a use of an inner class of a generic class, or
   * null if this method cannot determine it. For example, returns {@code Outer<String>} for the
   * name {@code Outer<String>.Inner} in {@code Outer<String>.Inner<Integer>}. For the simple name
   * {@code Inner}, the result is the type of the enclosing instance that is in scope.
   *
   * @param innerClassName the name of the inner class, without its type arguments
   * @param declaredEnclosingType the type that encloses the declaration of the inner class, such as
   *     {@code Outer<T>}
   * @return the parameterized type that encloses the use of the inner class, or null
   */
  private @Nullable DeclaredType enclosingTypeOfInnerClass(
      Tree innerClassName, TypeMirror declaredEnclosingType) {
    Tree name = innerClassName;
    while (name instanceof AnnotatedTypeTree annotatedTypeTree) {
      name = annotatedTypeTree.getUnderlyingType();
    }
    // The qualifier or enclosing class might inherit the inner class from a supertype, so use
    // `asSuper`.
    TypeMirror result = null;
    if (name instanceof MemberSelectTree memberSelect) {
      TypeMirror qualifierType = referenceTypeNamedBy(memberSelect.getExpression());
      if (qualifierType != null) {
        result = TypesUtils.asSuper(qualifierType, declaredEnclosingType, env);
      }
    } else {
      TypeMirror searchType = enclosingType;
      while (result == null && searchType.getKind() == TypeKind.DECLARED) {
        result = TypesUtils.asSuper(searchType, declaredEnclosingType, env);
        searchType = getTypeOfEnclosingClass((DeclaredType) searchType);
      }
    }
    // The result is not parameterized if the qualifier is a raw type, as in the illegal type
    // `Outer.Inner<Integer>`.
    return result instanceof DeclaredType declaredResult && ((Type) result).isParameterized()
        ? declaredResult
        : null;
  }

  /**
   * Returns the type that a name denotes when it is written without type arguments.
   *
   * <p>Looking up a name yields the type of its declaration, such as {@code G<T>} for {@code class
   * G<T>}. But the bare name of a generic class denotes its raw type, {@code G}. The bare name of a
   * non-generic inner class of a generic class denotes a member of a supertype of {@code site}. For
   * example, if {@code C} extends {@code Base<Integer>}, then within {@code C}, {@code Inner}
   * denotes {@code Base<Integer>.Inner}. javac uses the same rules.
   *
   * @param declaredType the type of the declaration that the name refers to
   * @param site the type that qualifies the name; for a simple name, the type of the class that
   *     encloses the name
   * @return the type that the name denotes
   */
  private TypeMirror typeOfBareName(TypeMirror declaredType, TypeMirror site) {
    if (declaredType.getKind() != TypeKind.DECLARED) {
      // A type variable.
      return declaredType;
    }
    TypeElement typeElement = (TypeElement) ((DeclaredType) declaredType).asElement();
    TypeMirror outerType = ((DeclaredType) typeElement.asType()).getEnclosingType();
    if (!typeElement.getTypeParameters().isEmpty() || outerType.getKind() != TypeKind.DECLARED) {
      return types.erasure(declaredType);
    }
    Type outerAtSite = javacTypes.asEnclosingSuper((Type) site, ((Type) outerType).tsym);
    if (outerAtSite == null || outerAtSite.getKind() != TypeKind.DECLARED) {
      // For example, the class is imported.
      return types.erasure(declaredType);
    }
    // If `outerAtSite` is raw, then the result is too.
    return types.getDeclaredType((DeclaredType) outerAtSite, typeElement);
  }

  @Override
  public JavaExpression visitUnary(UnaryTree exprTree, Void unused) {
    Tree.Kind treeKind = exprTree.getKind();
    JavaExpression operand = exprTree.getExpression().accept(this, null);
    TypeMirror type = unaryOperationType(treeKind, operand.getType());
    // This eliminates + when it does not change the type and performs constant-folding for -; it
    // could also do so for other operations.
    switch (treeKind) {
      case UNARY_PLUS -> {
        if (types.isSameType(type, operand.getType())) {
          return operand;
        }
      }
      case UNARY_MINUS -> {
        // A literal of a non-numeric type, such as a boolean, is not folded.
        if (operand instanceof ValueLiteral valueLiteral
            && TypesUtils.isNumericPrimitive(valueLiteral.getType())) {
          if (valueLiteral.getValue() instanceof Character c) {
            // Unary numeric promotion: the negation of a char is an int.
            valueLiteral = new ValueLiteral(types.getPrimitiveType(TypeKind.INT), (int) c);
          }
          return valueLiteral.negate();
        }
      }
      default -> {} // No optimization for this operand
    }
    return new UnaryOperation(type, treeKind, operand);
  }

  /**
   * Returns the type of the unary operation of the given kind whose operand has the given type.
   *
   * @param operationKind a unary operation's kind, such as {@code Tree.Kind.UNARY_MINUS}
   * @param operandType the type of the operation's operand
   * @return the type of the unary operation
   */
  private TypeMirror unaryOperationType(Tree.Kind operationKind, TypeMirror operandType) {
    return switch (operationKind) {
      case UNARY_PLUS, UNARY_MINUS, BITWISE_COMPLEMENT -> {
        // Unary numeric promotion (JLS 5.6):  for example, the negation of a byte is an int.
        TypeMirror unboxedType = TypesUtils.unboxedTypeOrSelf(operandType, types);
        TypeKind unboxedKind = unboxedType.getKind();
        yield (unboxedKind == TypeKind.BYTE
                || unboxedKind == TypeKind.SHORT
                || unboxedKind == TypeKind.CHAR)
            ? types.getPrimitiveType(TypeKind.INT)
            : unboxedType;
      }
      case LOGICAL_COMPLEMENT -> booleanTypeMirror;
      // An increment or decrement has the type of its variable.
      default -> operandType;
    };
  }

  @Override
  public JavaExpression visitBinary(BinaryTree exprTree, Void unused) {
    Tree.Kind operator = exprTree.getKind();
    JavaExpression leftJe = exprTree.getLeftOperand().accept(this, null);
    JavaExpression rightJe = exprTree.getRightOperand().accept(this, null);
    TypeMirror leftType = leftJe.getType();
    TypeMirror rightType = rightJe.getType();
    TypeMirror leftUnboxedType = TypesUtils.unboxedTypeOrSelf(leftType, types);
    TypeMirror rightUnboxedType = TypesUtils.unboxedTypeOrSelf(rightType, types);
    TypeMirror type;
    // isSubtype() first does the cheaper test isSameType(), so no need to do it here.
    if (operator == Tree.Kind.PLUS
        && (TypesUtils.isString(leftType) || TypesUtils.isString(rightType))) {
      // JLS 15.18.1 says, "If only one operand expression is of type String, then string
      // conversion is performed on the other operand to produce a string at run time."
      type = stringTypeMirror;
    } else if (SHIFT_OPERATORS.contains(operator)) {
      // JLS 15.19:  each operand of a shift must be convertible to a primitive integral type.
      if (!TypesUtils.isIntegralPrimitive(leftUnboxedType)
          || !TypesUtils.isIntegralPrimitive(rightUnboxedType)) {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(),
                String.format(
                    "non-integral operand types %s %s for %s", leftType, rightType, exprTree)));
      }
      // The type of a shift is the type of its left operand after unary numeric promotion, which
      // converts a byte, short, or char to int.  The right operand is promoted independently.
      type =
          types.getPrimitiveType(
              TypeKindUtils.widenedNumericType(leftUnboxedType.getKind(), TypeKind.INT));
    } else if (operator == Tree.Kind.CONDITIONAL_AND || operator == Tree.Kind.CONDITIONAL_OR) {
      // JLS 15.23 and 15.24:  each operand of && or || must be of type boolean or Boolean.
      if (leftUnboxedType.getKind() != TypeKind.BOOLEAN
          || rightUnboxedType.getKind() != TypeKind.BOOLEAN) {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(),
                String.format(
                    "non-boolean operand types %s %s for %s", leftType, rightType, exprTree)));
      }
      type = booleanTypeMirror;
    } else if ((operator == Tree.Kind.EQUAL_TO || operator == Tree.Kind.NOT_EQUAL_TO)
        && !leftType.getKind().isPrimitive()
        && !rightType.getKind().isPrimitive()) {
      // Reference equality (JLS 15.21.3):  the operands are not unboxed, and a casting conversion
      // must be able to convert the type of one operand to the type of the other.  For example,
      // `i == l` is illegal for `Integer i` and `Long l`, but `t == u` is legal for type variables
      // `<T, U>`.  javac performs the same test.
      if (javacTypes.isCastable((Type) leftType, (Type) rightType, new Warner())) {
        type = booleanTypeMirror;
      } else {
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(),
                String.format("inconsistent types %s %s for %s", leftType, rightType, exprTree)));
      }
    } else if (TypesUtils.isNumericPrimitive(leftUnboxedType)
        && TypesUtils.isNumericPrimitive(rightUnboxedType)) {
      // Binary numeric promotion (JLS 5.6), after unboxing if necessary:  for example, the sum of
      // two shorts is an int, and the sum of an Integer and a long is a long.
      type =
          COMPARISON_OPERATORS.contains(operator)
              ? booleanTypeMirror
              : types.getPrimitiveType(
                  TypeKindUtils.widenedNumericType(leftUnboxedType, rightUnboxedType));
    } else if (leftUnboxedType.getKind() == TypeKind.BOOLEAN
        && rightUnboxedType.getKind() == TypeKind.BOOLEAN) {
      // An operation on two booleans, after unboxing if necessary, such as == or &&.
      type = booleanTypeMirror;
    } else if (COMPARISON_OPERATORS.contains(operator)) {
      if (types.isSubtype(leftType, rightType) || types.isSubtype(rightType, leftType)) {
        type = booleanTypeMirror;
      } else {
        // Don't fall through, issue an error immediately instead.
        throw new JavaExpressionParseExceptionUnchecked(
            JavaExpressionParseException.construct(
                exprTree.toString(),
                String.format("inconsistent types %s %s for %s", leftType, rightType, exprTree)));
      }
    } else if (types.isSubtype(leftType, rightType)) {
      type = rightType;
    } else if (types.isSubtype(rightType, leftType)) {
      type = leftType;
    } else {
      throw new JavaExpressionParseExceptionUnchecked(
          JavaExpressionParseException.construct(
              exprTree.toString(),
              String.format("inconsistent types %s %s for %s", leftType, rightType, exprTree)));
    }
    return new BinaryOperation(type, operator, leftJe, rightJe);
  }

  /**
   * Converts the Javac {@link JCTree} to a {@link TypeMirror}. Returns null if {@code tree} is not
   * handled; this method does not handle type variables, union types, or intersection types.
   *
   * @param typeTree a type
   * @return a TypeMirror corresponding to {@code typeTree}, or null if {@code typeTree} isn't
   *     handled
   * @throws JavaExpressionParseExceptionUnchecked if {@code typeTree} contains an unknown name
   */
  private @Nullable TypeMirror convertTreeToTypeMirror(JCTree typeTree) {
    if (typeTree instanceof MemberSelectTree memberSelectTree) {
      String identifier = memberSelectTree.getIdentifier().toString();
      ExpressionTree parsed = JavacParse.parseExpression(identifier);

      if (parsed instanceof IdentifierTree identTree) {
        return identTree.accept(this, null).getType();
      } else {
        String msg =
            String.format(
                "parsed is not IdentifierTree: %s [%s]", parsed, parsed.getClass().getSimpleName());
        throw new BugInCF(msg);
      }
    } else if (typeTree instanceof IdentifierTree identTree2) {
      return identTree2.accept(this, null).getType();
    } else if (typeTree instanceof JCTree.JCPrimitiveTypeTree primitiveTypeTree) {
      return switch (primitiveTypeTree.getPrimitiveTypeKind()) {
        case BOOLEAN -> types.getPrimitiveType(TypeKind.BOOLEAN);
        case BYTE -> types.getPrimitiveType(TypeKind.BYTE);
        case SHORT -> types.getPrimitiveType(TypeKind.SHORT);
        case INT -> types.getPrimitiveType(TypeKind.INT);
        case CHAR -> types.getPrimitiveType(TypeKind.CHAR);
        case FLOAT -> types.getPrimitiveType(TypeKind.FLOAT);
        case LONG -> types.getPrimitiveType(TypeKind.LONG);
        case DOUBLE -> types.getPrimitiveType(TypeKind.DOUBLE);
        case VOID -> types.getNoType(TypeKind.VOID);
        default -> null;
      };
    } else if (typeTree instanceof JCTree.JCArrayTypeTree arrayTypeTree) {
      TypeMirror componentType = convertTreeToTypeMirror(arrayTypeTree.getType());
      if (componentType == null) {
        return null;
      }
      return types.getArrayType(componentType);
    } else if (typeTree instanceof JCTree.JCAnnotatedType annotatedType) {
      return convertTreeToTypeMirror(annotatedType.getUnderlyingType());
    } else if (typeTree instanceof JCTree.JCTypeApply typeApply) {
      return convertTreeToTypeMirror(typeApply.getType());
    } else {
      System.out.printf(
          "convertTreeToTypeMirror does not handle %s [%s]%n",
          typeTree, typeTree.getClass().getSimpleName());
      return null;
    }
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Contexts
  //

  /**
   * Returns the innermost enclosing class. Returns Type.noType if the argument is a top-level
   * class.
   *
   * <p>If the innermost enclosing class is static, this method returns that class. By contrast,
   * {@link DeclaredType#getEnclosingType()} returns the innermost enclosing class that is not
   * static.
   *
   * @param type a DeclaredType
   * @return the innermost enclosing class or Type.noType
   */
  private static TypeMirror getTypeOfEnclosingClass(DeclaredType type) {
    if (type instanceof ClassType classType) {
      // enclClass() needs to be called on tsym.owner, because tsym.enclClass() == tsym.
      Symbol sym = classType.tsym.owner;
      if (sym == null) {
        return com.sun.tools.javac.code.Type.noType;
      }

      ClassSymbol cs = sym.enclClass();
      if (cs == null) {
        return com.sun.tools.javac.code.Type.noType;
      }

      return cs.asType();
    } else {
      return type.getEnclosingType();
    }
  }
}
