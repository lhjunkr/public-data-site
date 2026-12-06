package kr.hojun.policymatch.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 관리자 카카오 회원번호 목록(admin.kakao-member-nos) 읽기. 스프링 없이 확인한다. */
class AdminMembersTest {

    @Test
    void 쉼표로_구분하고_앞뒤_공백과_빈칸은_무시한다() {
        AdminMembers admins = new AdminMembers(" 4321098765 , 1234567890,, ");

        assertEquals(2, admins.count());
        assertTrue(admins.contains("4321098765"));
        assertTrue(admins.contains("1234567890"));
        assertFalse(admins.contains("123"));
        assertFalse(admins.contains(null));
    }

    @Test
    void 비어_있으면_관리자가_없다() {
        assertEquals(0, new AdminMembers("").count());
        assertEquals(0, new AdminMembers("   ").count());
        assertEquals(0, AdminMembers.none().count());
    }

    @Test
    void 회원번호가_아닌_값이_있으면_앱을_띄우지_않는다() {
        for (String bad : new String[] {"abc", "0123", "123 456", "12a", "-5", "12345678901234567890"}) {
            assertThrows(IllegalStateException.class, () -> new AdminMembers(bad), "값=" + bad);
        }
    }
}
