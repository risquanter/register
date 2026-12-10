package com.risquanter.register.domain.data.iron

import zio.test.*
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*

import com.risquanter.register.domain.errors.{ErrorLocation, FieldProblem, ValidationError, ValueFormat}

object OpaqueTypesSpec extends ZIOSpecDefault {

  /** vql-engine's `TokenText.MaxLength`: the longest word or variable name its lexer emits. */
  private val MaxWordLength: Int = 64

  /** vql-engine's `TokenText.MaxDecimalLength`: the longest decimal or literal its lexer emits. */
  private val MaxDecimalLength: Int = 129

  /** A decimal of `length` characters: a digit, a dot, and digits. */
  private def decimalOf(length: Int): String = "0." + "1" * (length - 2)

  def spec = suite("OpaqueTypes")(
    suite("SafeShortStr type alias")(
      test("accepts valid non-blank string under 50 chars") {
        val validString = "Valid Name"
        val result: Either[String, SafeShortStr] = validString.refineEither
        assertTrue(result.isRight)
      },
      
      test("rejects blank string") {
        val blankString = "   "
        val result: Either[String, SafeShortStr] = blankString.refineEither
        assertTrue(result.isLeft)
      },
      
      test("rejects string over 50 chars") {
        val longString = "a" * 51
        val result: Either[String, SafeShortStr] = longString.refineEither
        assertTrue(result.isLeft)
      },
      
      test("can be used as a SafeShortStr value") {
        val refined: SafeShortStr = "Valid Name".refineUnsafe
        assertTrue(refined == "Valid Name")
      }
    ),
    
    suite("SafeExtraShortStr type alias")(
      test("accepts string under 20 chars") {
        val validString = "Short"
        val result: Either[String, SafeExtraShortStr] = validString.refineEither
        assertTrue(result.isRight)
      },
      
      test("rejects string over 20 chars") {
        val longString = "a" * 21
        val result: Either[String, SafeExtraShortStr] = longString.refineEither
        assertTrue(result.isLeft)
      }
    ),
    
    suite("NonNegativeLong type alias")(
      test("accepts zero") {
        val result: Either[String, NonNegativeLong] = 0L.refineEither
        assertTrue(result.isRight)
      },
      
      test("accepts positive number") {
        val result: Either[String, NonNegativeLong] = 100L.refineEither
        assertTrue(result.isRight)
      },
      
      test("rejects negative number") {
        val result: Either[String, NonNegativeLong] = (-1L).refineEither
        assertTrue(result.isLeft)
      },
      
      test("can be used as NonNegativeLong value") {
        val id: NonNegativeLong = 42L.refineUnsafe
        assertTrue(id == 42L)
      }
    ),
    
    suite("OpenProbability type alias")(
      test("accepts value between 0 and 1") {
        val result: Either[String, OpenProbability] = 0.5.refineEither
        assertTrue(result.isRight)
      },

      test("rejects 0.0") {
        val result: Either[String, OpenProbability] = 0.0.refineEither
        assertTrue(result.isLeft)
      },

      test("rejects 1.0") {
        val result: Either[String, OpenProbability] = 1.0.refineEither
        assertTrue(result.isLeft)
      },

      test("can be used as OpenProbability value") {
        val prob: OpenProbability = 0.75.refineUnsafe
        assertTrue(prob == 0.75)
      }
    ),

    suite("Probability type alias")(
      test("accepts 0.0 (event that never occurs)") {
        val result: Either[String, Probability] = 0.0.refineEither
        assertTrue(result.isRight)
      },

      test("accepts 1.0 (event that always occurs)") {
        val result: Either[String, Probability] = 1.0.refineEither
        assertTrue(result.isRight)
      },

      test("rejects value below 0.0") {
        val result: Either[String, Probability] = (-0.001).refineEither
        assertTrue(result.isLeft)
      },

      test("rejects value above 1.0") {
        val result: Either[String, Probability] = 1.001.refineEither
        assertTrue(result.isLeft)
      }
    ),

    suite("SafeName opaque type")(
      test("can be created from SafeNameStr") {
        val validStr: SafeNameStr = "John Doe".refineUnsafe
        val name: SafeName.SafeName = SafeName.SafeName(validStr)
        assertTrue(name.value == "John Doe")
      },
      
      test("value method returns underlying string") {
        val name: SafeName.SafeName = SafeName.SafeName("Jane Smith".refineUnsafe)
        val extracted: String = name.value
        assertTrue(extracted == "Jane Smith")
      },
      
      test("unapply allows pattern matching") {
        val name: SafeName.SafeName = SafeName.SafeName("Alice".refineUnsafe)
        
        val result = name match {
          case SafeName.SafeName(value) => value
        }
        
        assertTrue(result == "Alice")
      },
      
      test("is distinct from Email type at compile time") {
        val name: SafeName.SafeName = SafeName.SafeName("John".refineUnsafe)
        val email: Email.Email = Email.Email("john@test.com".refineUnsafe)
        
        // If we tried: val x: SafeName.SafeName = email
        // Compiler would reject it because they're different opaque types
        assertTrue(
          name.value == "John" &&
          email.value == "john@test.com"
        )
      },
      
      test("fromString accepts valid name") {
        val result = SafeName.fromString("Valid Name")
        assertTrue(
          result.isRight &&
          result.map(_.value).contains("Valid Name")
        )
      },
      
      test("fromString rejects invalid name") {
        val result = SafeName.fromString("")
        assertTrue(result.isLeft)
      },

      test("fromString rejects name with forbidden characters") {
        // Characters outside ^[A-Za-z0-9 /\\-]+$ are rejected (e.g. &, (, ), quotes)
        val ampersand = SafeName.fromString("Technology & Cyber")
        val parens    = SafeName.fromString("Data Breach (PII)")
        val quote     = SafeName.fromString("foo\"bar")
        assertTrue(
          ampersand.isLeft,
          parens.isLeft,
          quote.isLeft
        )
      }
    ),

    suite("QueryVariable opaque type")(
      test("accepts a name the query parser accepts as a variable") {
        assertTrue(
          QueryVariable.fromString("y").map(_.value) == Right("y"),
          QueryVariable.fromString("node_2").map(_.value) == Right("node_2")
        )
      },
      test("refuses an empty name, a leading digit or underscore, an apostrophe and a non-ASCII letter") {
        assertTrue(
          QueryVariable.fromString("").isLeft,
          QueryVariable.fromString("2x").isLeft,
          QueryVariable.fromString("_x").isLeft,
          QueryVariable.fromString("x'").isLeft,
          QueryVariable.fromString("é").isLeft
        )
      },
      test("accepts a name at the engine's word bound and refuses one character past it") {
        assertTrue(
          QueryVariable.fromString("x" * MaxWordLength).isRight,
          QueryVariable.fromString("x" * (MaxWordLength + 1)).isLeft
        )
      }
    ),

    suite("QueryWord opaque type")(
      // The engine's lexer alphabet is ASCII letters, digits, '_' and "'".
      test("accepts a word the engine's lexer emits, apostrophe and leading digit included") {
        assertTrue(
          QueryWord.fromString("leaf").map(_.value) == Right("leaf"),
          QueryWord.fromString("x'").map(_.value) == Right("x'"),
          QueryWord.fromString("2_b").map(_.value) == Right("2_b")
        )
      },
      test("refuses an empty word, a space, a dot, a markup character and a non-ASCII letter") {
        assertTrue(
          QueryWord.fromString("").isLeft,
          QueryWord.fromString("a b").isLeft,
          QueryWord.fromString("1.5").isLeft,
          QueryWord.fromString("<b>").isLeft,
          QueryWord.fromString("é").isLeft
        )
      },
      test("accepts a word at the engine's word bound and refuses one character past it") {
        assertTrue(
          QueryWord.fromString("w" * MaxWordLength).isRight,
          QueryWord.fromString("w" * (MaxWordLength + 1)).isLeft
        )
      }
    ),

    suite("QueryDecimal opaque type")(
      test("accepts digits, a dot and digits") {
        assertTrue(QueryDecimal.fromString("0.25").map(_.value) == Right("0.25"))
      },
      test("refuses a bare integer, a missing side and a sign") {
        assertTrue(
          QueryDecimal.fromString("25").isLeft,
          QueryDecimal.fromString(".5").isLeft,
          QueryDecimal.fromString("5.").isLeft,
          QueryDecimal.fromString("-0.5").isLeft
        )
      },
      test("accepts a decimal at the engine's decimal bound and refuses one character past it") {
        assertTrue(
          QueryDecimal.fromString(decimalOf(MaxDecimalLength)).isRight,
          QueryDecimal.fromString(decimalOf(MaxDecimalLength + 1)).isLeft
        )
      }
    ),

    suite("QueryLiteral opaque type")(
      test("accepts the literal alphabet, and the empty literal") {
        assertTrue(
          QueryLiteral.fromString("Cyber Attack").map(_.value) == Right("Cyber Attack"),
          QueryLiteral.fromString("IT/Ops_1.2+x-y").map(_.value) == Right("IT/Ops_1.2+x-y"),
          QueryLiteral.fromString("").map(_.value) == Right("")
        )
      },
      test("refuses an apostrophe, a double quote, markup characters, a newline and a non-ASCII letter") {
        assertTrue(
          QueryLiteral.fromString("O'Brien").isLeft,
          QueryLiteral.fromString("a\"b").isLeft,
          QueryLiteral.fromString("<b>").isLeft,
          QueryLiteral.fromString("a&b").isLeft,
          QueryLiteral.fromString("a\nb").isLeft,
          QueryLiteral.fromString("é").isLeft
        )
      },
      test("accepts a literal at the engine's decimal bound and refuses one character past it") {
        assertTrue(
          QueryLiteral.fromString("a" * MaxDecimalLength).isRight,
          QueryLiteral.fromString("a" * (MaxDecimalLength + 1)).isLeft
        )
      }
    ),

    suite("Email opaque type")(
      test("can be created from SafeShortStr") {
        val email: Email.Email = Email.Email("test@example.com".refineUnsafe)
        assertTrue(email.value == "test@example.com")
      },
      
      test("unapply works for Email") {
        val email: Email.Email = Email.Email("user@test.com".refineUnsafe)
        
        val result = email match {
          case Email.Email(value) => value
        }
        
        assertTrue(result == "user@test.com")
      },
      
      test("fromString accepts valid email") {
        val result = Email.fromString("user@test.com")
        assertTrue(
          result.isRight &&
          result.map(_.value).contains("user@test.com")
        )
      },
      
      test("fromString rejects invalid email") {
        val result = Email.fromString("notanemail")
        assertTrue(result.isLeft)
      }
    ),
    
    suite("Url opaque type")(
      test("can be created from SafeShortStr") {
        val url: Url.Url = Url.Url("http://example.com".refineUnsafe)
        assertTrue(url.value == "http://example.com")
      },
      
      test("unapply works for Url") {
        val url: Url.Url = Url.Url("https://test.org".refineUnsafe)
        
        val result = url match {
          case Url.Url(value) => value
        }
        
        assertTrue(result == "https://test.org")
      },
      
      test("fromString accepts valid url") {
        val result = Url.fromString("https://test.org")
        assertTrue(
          result.isRight &&
          result.map(_.value).contains("https://test.org")
        )
      },
      
      test("fromString rejects invalid url") {
        val result = Url.fromString("notaurl")
        assertTrue(result.isLeft)
      }
    ),
    
    suite("SafeId opaque type (ULID)")(
      test("accepts canonical ULID") {
        val result = SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FAV")
        assertTrue(result.isRight)
      },
      
      test("normalizes lowercase ULID to uppercase") {
        val result = SafeId.fromString("01arz3ndektsv4rrffq69g5fav")
        assertTrue(result.exists(_.value == "01ARZ3NDEKTSV4RRFFQ69G5FAV"))
      },
      
      test("rejects invalid character") {
        val result = SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FA!")
        assertTrue(result.isLeft)
      },
      
      test("rejects wrong length") {
        val result = SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FA")
        assertTrue(result.isLeft)
      },
      
      test("can extract canonical value from SafeId") {
        val result = SafeId.fromString("01arz3ndektsv4rrffq69g5fav")
        assertTrue(
          result.isRight &&
          result.map(_.value).contains("01ARZ3NDEKTSV4RRFFQ69G5FAV")
        )
      }
    ),

    suite("BranchRef.scenario composer")(
      test("composes a fully lowercase branch even though WorkspaceId's canonical ULID is uppercase") {
        val wsId = WorkspaceId(SafeId.fromString("01arz3ndektsv4rrffq69g5fav").toOption.get)
        val name = ScenarioName.fromString("stress-2026").toOption.get
        val result = BranchRef.scenario(wsId, name)
        assertTrue(
          result.isRight &&
          result.map(_.toBranchRef).contains("scenarios.01arz3ndektsv4rrffq69g5fav.stress-2026")
        )
      },

      test("produces a value that itself satisfies BranchRefConstraint (round-trips through fromString)") {
        val wsId = WorkspaceId(SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FAV").toOption.get)
        val name = ScenarioName.fromString("New Vendor Risk").toOption.get
        val composed = BranchRef.scenario(wsId, name).toOption.get
        val reparsed = BranchRef.fromString(composed.toBranchRef)
        assertTrue(reparsed.contains(composed))
      },

      test("uppercase- and lowercase-input WorkspaceIds normalize to the identical composed branch") {
        val wsIdUpper = WorkspaceId(SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FAV").toOption.get)
        val wsIdLower = WorkspaceId(SafeId.fromString("01arz3ndektsv4rrffq69g5fav").toOption.get)
        val name = ScenarioName.fromString("draft-v1").toOption.get
        assertTrue(
          BranchRef.scenario(wsIdUpper, name) == BranchRef.scenario(wsIdLower, name)
        )
      }
    ),

    suite("StoreBranch.fromString — a stored branch name refined to its kind")(
      test("main and a scenario branch read as branch references") {
        val wsId = WorkspaceId(SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FAV").toOption.get)
        val name = ScenarioName.fromString("draft-v1").toOption.get
        val scenario = BranchRef.scenario(wsId, name).toOption.get
        assertTrue(
          StoreBranch.fromString("main", ErrorLocation.Whole) == Right(BranchRef.Main),
          StoreBranch.fromString(scenario.toBranchRef, ErrorLocation.Whole) == Right(scenario)
        )
      },
      test("a merge's staging branch reads as a staging reference") {
        val wsId = WorkspaceId(SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FAV").toOption.get)
        val name = ScenarioName.fromString("draft-v1").toOption.get
        val staging = MergeStagingRef.forScenario(wsId, name)
        assertTrue(StoreBranch.fromString(staging.toBranchRef, ErrorLocation.Whole) == Right(staging))
      },
      test("the staging branch of the longest scenario name satisfies its constraint") {
        val wsId = WorkspaceId(SafeId.fromString("01ARZ3NDEKTSV4RRFFQ69G5FAV").toOption.get)
        val name = ScenarioName.fromString("a" * 64).toOption.get
        val staging = MergeStagingRef.forScenario(wsId, name)
        assertTrue(StoreBranch.fromString(staging.toBranchRef, ErrorLocation.Whole) == Right(staging))
      },
      test("a name this service gives no branch is refused as a branch name, at the given location") {
        assertTrue(
          StoreBranch.fromString("feature/x", ErrorLocation.Whole) ==
            Left(List(ValidationError(ErrorLocation.Whole, FieldProblem.WrongFormat(ValueFormat.BranchName))))
        )
      }
    ),

    suite("SafeName.requireDistinct — the one definition of node-name uniqueness")(
      test("no repeated name is accepted") {
        assertTrue(SafeName.requireDistinct(names("Outage", "Breach", "Fire"), at).isSuccess)
      },

      test("a name appearing twice produces one refusal naming both occurrences") {
        assertTrue(refusalsOf("Outage", "Breach", "Outage") == List(duplicateName("Outage", 2)))
      },

      test("a name appearing three times is still one refusal, counting all three") {
        assertTrue(refusalsOf("Outage", "Outage", "Outage") == List(duplicateName("Outage", 3)))
      },

      test("several repeated names come back ascending, whatever order they occurred in") {
        assertTrue(
          refusalsOf("Zeta", "Alpha", "Zeta", "Mid", "Alpha", "Mid") == List(
            duplicateName("Alpha", 2),
            duplicateName("Mid", 2),
            duplicateName("Zeta", 2)
          )
        )
      },

      test("an empty input is accepted") {
        assertTrue(SafeName.requireDistinct(Seq.empty, at).isSuccess)
      },

      test("equality is exact, so a doubled inner space makes two distinct names") {
        // SafeName permits a space and normalises nothing, so these do not
        // collide. Hypertext collapses the repeated space when rendering, which
        // is why the property is pinned rather than assumed.
        assertTrue(SafeName.requireDistinct(names("Server Outage", "Server  Outage"), at).isSuccess)
      },

      test("equality is case-sensitive, so differing case makes two distinct names") {
        assertTrue(SafeName.requireDistinct(names("Outage", "outage"), at).isSuccess)
      }
    ),

    suite("identifier ordering")(
      test("node identifiers sort by their text, whatever order they arrive in") {
        val ids = ulids.map(s => NodeId.fromString(s).toOption.get)
        assertTrue(ids.sorted == ids.reverse.sorted, ids.sorted.map(_.value) == ulids.sorted)
      },
      test("two distinct node identifiers never compare equal") {
        val List(a, b) = ulids.take(2).map(s => NodeId.fromString(s).toOption.get)
        assertTrue(NodeId.ordering.compare(a, b) != 0)
      },
      test("mitigation identifiers sort by their text, whatever order they arrive in") {
        val ids = ulids.map(s => MitigationId.fromString(s).toOption.get)
        assertTrue(ids.sorted == ids.reverse.sorted, ids.sorted.map(_.value) == ulids.sorted)
      },
      test("two distinct mitigation identifiers never compare equal") {
        val List(a, b) = ulids.take(2).map(s => MitigationId.fromString(s).toOption.get)
        assertTrue(MitigationId.ordering.compare(a, b) != 0)
      }
    )
  )

  /** Three valid identifiers, not in text order. */
  private val ulids: List[String] =
    List("01BX5ZZKBKACTAV9WEVGEMMVRZ", "01ARZ3NDEKTSV4RRFFQ69G5FAV", "01CAT0000000000000000000AA")

  /** The location these tests pass in, so each refusal can be compared whole. */
  private val at: ErrorLocation = ErrorLocation.Whole

  /** The refusals `requireDistinct` produced, in the order it produced them. */
  private def refusalsOf(values: String*): List[ValidationError] =
    SafeName
      .requireDistinct(names(values*), at)
      .toEither
      .swap
      .toOption
      .toList
      .flatMap(_.toList)

  /** The refusal one repeated name produces. */
  private def duplicateName(name: String, occurrences: Int): ValidationError =
    ValidationError(at, FieldProblem.DuplicateNodeName(names(name).head, NonNegativeInt.count(occurrences)))

  /** Refines each literal, failing the test immediately on one that does not —
    * every literal here is inside SafeName's whitelist. */
  private def names(values: String*): Seq[SafeName.SafeName] =
    values.map(v => SafeName.fromString(v).getOrElse(throw new IllegalArgumentException(s"not a SafeName: $v")))
}
