package vn.edu.usth.hanoilens.modules.event.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Unit tests for the deterministic tourism/cultural event filter in {@link EventImportService}. */
class TourismEventFilterTest {

    @Test
    void acceptsVietnameseAndEnglishTourismCulturalEvents() {
        assertThat(EventImportService.isTourismEvent(
                "Triển lãm Thư pháp Xuân", "Trưng bày thư pháp tại Văn Miếu", "Văn Miếu – Quốc Tử Giám")).isTrue();
        assertThat(EventImportService.isTourismEvent(
                "Hanoi Old Quarter Heritage Walking Tour", "Explore historic temples and street food", "Hoàn Kiếm")).isTrue();
        assertThat(EventImportService.isTourismEvent(
                "Đêm nhạc Ca trù Phố cổ", "Biểu diễn âm nhạc dân tộc miễn phí", "Phố đi bộ Hồ Gươm")).isTrue();
        assertThat(EventImportService.isTourismEvent(
                "Hanoi Language & Cultural Night | Free Vietnamese Class & Language Exchange",
                "Practice Vietnamese and meet locals", "Hanoi Exploring Coffee")).isTrue();
        assertThat(EventImportService.isTourismEvent(
                "ICUC Hanoi Burns Supper '27 - Card Payment",
                "Annual dinner at Sheraton", "Sheraton Hanoi Hotel")).isTrue();
    }

    @Test
    void rejectsOnlineWebinarsAndNonTourismEvents() {
        assertThat(EventImportService.isTourismEvent(
                "Careers in Tech, Data & AI", "Virtual career panel", "Eventbrite Hanoi")).isFalse();
        assertThat(EventImportService.isTourismEvent(
                "International Conference on Type 2 Diabetes", "Medical research symposium", "Hanoi")).isFalse();
        assertThat(EventImportService.isTourismEvent(
                "Freelancing with ADHD Workshop", "Online productivity session", "Eventbrite Hanoi")).isFalse();
        assertThat(EventImportService.isTourismEvent(
                "Cash Flow, Capital & Resilience: Financial Mastery for Businessmen", "Finance seminar", "Hanoi")).isFalse();
        assertThat(EventImportService.isTourismEvent(
                "LoveLink Singles Party | New Year, New Me", "Meet singles", "LEGARA SIP AND SPILL")).isFalse();
        assertThat(EventImportService.isTourismEvent(
                "YADA game nites @The Root-2", "Weekly boardgame hangout", "The Root-2")).isFalse();
        assertThat(EventImportService.isTourismEvent(
                "(Online/Free) Free English Conversation Club", "Join via Zoom", "Meetup Hanoi")).isFalse();
    }
}
