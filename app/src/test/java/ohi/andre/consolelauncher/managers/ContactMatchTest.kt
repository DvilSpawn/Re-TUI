package ohi.andre.consolelauncher.managers

import ohi.andre.consolelauncher.managers.ContactManager.Person
import org.junit.Assert.assertEquals
import org.junit.Test

/** contacts -rm and -edit act on one match only, so everyone who fits has to be found. */
class ContactMatchTest {
    private val ann = Person(1, "a", "Ann Lee", listOf("555-0100", "+44 20 5550 0101"))
    private val otherAnn = Person(2, "b", "ann lee", listOf("555-0102"))
    private val bob = Person(3, "c", "Bob", listOf("555-0103", "555-0199"))
    private val housemate = Person(4, "d", "Carla", listOf("(555) 0199"))
    private val noNumber = Person(5, "e", "Bob", emptyList())
    private val emoji = Person(6, "f", "🍕", listOf("555-0104"))

    private fun ids(typed: String, vararg people: Person) = ContactManager.matching(typed, people.toList()).map { it.id }

    @Test fun twoPeopleWithTheSameNameBothMatch() {
        assertEquals(listOf(1L, 2L), ids("Ann Lee", ann, otherAnn, bob))
        assertEquals(listOf(3L, 5L), ids("Bob", ann, bob, noNumber))
    }

    @Test fun aSharedNumberMatchesEveryoneWhoHasIt() {
        assertEquals(listOf(3L, 4L), ids("555-0199", ann, bob, housemate))
        assertEquals(listOf(3L, 4L), ids("5550199", ann, bob, housemate))
    }

    @Test fun onePersonWithSeveralNumbersIsOneMatch() {
        for (typed in listOf("Ann Lee", "555-0100", "+44 20 5550 0101", "+442055500101")) {
            assertEquals(typed, listOf(1L), ids(typed, ann, bob, housemate))
        }
    }

    @Test fun aNumberOnlyOneOfThemHasTellsTwoNamesakesApart() = assertEquals(listOf(2L), ids("555-0102", ann, otherAnn, bob))

    @Test fun capitalsAndSpacesAroundTheNameDoNotMatter() {
        assertEquals(listOf(1L), ids("  aNN lEE ", ann, bob))
        assertEquals(listOf(7L), ids("josé núñez", Person(7, "g", "José Núñez ", listOf("555-0105")), bob))
    }

    @Test fun whatNobodyHasMatchesNobody() {
        for (typed in listOf("555-0000", "555", "Ann", "Ann Lee Smith", "", " ")) {
            assertEquals(typed, emptyList<Long>(), ids(typed, ann, bob, housemate, emoji, Person(8, null, "", listOf("-"))))
        }
    }

    @Test fun aNameWithoutLettersIsStillAName() {
        assertEquals(listOf(6L), ids("🍕", ann, emoji, Person(8, null, "", listOf("-"))))
    }

    @Test fun matchesAreListedAsInTheFullList() =
        assertEquals("Ann Lee\n\t555-0100\n\t+44 20 5550 0101", ContactManager.listed(ann.name, ann.numbers))
}
