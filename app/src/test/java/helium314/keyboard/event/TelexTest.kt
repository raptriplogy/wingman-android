package helium314.keyboard.event

import org.junit.Assert.assertEquals
import org.junit.Test

class TelexTest {
    private fun type(keys: String) = TelexWord().apply { keys.forEach { if (it == '<') delete() else type(it) } }.text
    private fun check(vararg cases: Pair<String, String>) = cases.forEach { (keys, want) -> assertEquals(keys, want, type(keys)) }

    @Test fun commonWords() = check(
        "tieengs" to "tiếng", "vieetj" to "việt", "tieesng" to "tiếng", "ddi" to "đi", "dduwowcj" to "được", "dduowcj" to "được",
        "khoong" to "không", "chaof" to "chào", "banj" to "bạn", "camr" to "cảm", "own" to "ơn",
        "nguwowif" to "người", "nguowif" to "người", "nuwowcs" to "nước", "ruwowuj" to "rượu", "truowngf" to "trường",
        "thuowr" to "thuở", "thuowng" to "thương", "yeeu" to "yêu", "nhieeuf" to "nhiều", "khuyeen" to "khuyên", "quys" to "quý",
        "gif" to "gì", "giaf" to "già", "gios" to "gió", "quaf" to "quà", "quaans" to "quấn", "hoaf" to "hòa", "hoafn" to "hoàn",
        "thuys" to "thúy", "muaf" to "mùa", "muwa" to "mưa", "muaw" to "mưa", "nguwax" to "ngữa", "xoawn" to "xoăn", "laauj" to "lậu",
        "ddaays" to "đấy", "uoongs" to "uống", "caf" to "cà", "phee" to "phê", "cuoois" to "cuối", "tuaanf" to "tuần", "eesch" to "ếch",
        "nhw" to "như", "tw" to "tư", "lichj" to "lịch", "xinh" to "xinh", "hojc" to "học", "nghix" to "nghĩ", "mowis" to "mới",
        "guwri" to "gửi", "huwux" to "hữu", "toois" to "tối", "cuxng" to "cũng")

    @Test fun marksAtTheEnd() = check("tienges" to "tiếng", "duongwdf" to "đường", "vietej" to "việt", "dand" to "đan")

    @Test fun capitals() = check("DDi" to "Đi", "Ddi" to "Đi", "VIEETJ" to "VIỆT", "Anhs" to "Ánh", "OWn" to "Ơn")

    @Test fun sameKeyAgainTakesItBack() = check("ass" to "as", "aaa" to "aa", "ddd" to "dd", "uww" to "uw", "tess" to "tes", "tesst" to "test",
        "xooong" to "xoong", "asz" to "a")

    @Test fun otherWordsStayAsTyped() = check("hello" to "hello", "web" to "web", "wifi" to "wifi", "facebook" to "facebook", "zalo" to "zalo",
        "meeting" to "meeting", "need" to "need", "good" to "good", "book" to "book", "Google" to "Google", "deadline" to "deadline",
        "feedback" to "feedback", "free" to "free", "week" to "week", "email" to "email", "order" to "order", "ok" to "ok", "like" to "like", "game" to "game")

    @Test fun shortForms() = check("ddc" to "đc", "ddt" to "đt", "nhuwg" to "nhưg", "ddug" to "đug", "zaayj" to "zậy", "zoo" to "zô", "ruif" to "rùi",
        "nhww" to "nhw")

    @Test fun afterADelete() = check("banj<" to "bạ", "bann<j" to "bạn", "chaofo<" to "chào", "d<ddi" to "đi")
}
