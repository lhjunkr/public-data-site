package kr.hojun.policymatch.collect;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 화면 하단의 "정책 정보 기준 시각" API.
 *
 * 기준 시각 = 마지막으로 성공한 수집의 시작 시각 = 원본에서 정책을 마지막으로 받아 온 시각.
 * 지금은 온통청년(youth) 기준이다. 출처별 시각을 따로 보여 줄지는 아직 정하지 않았다.
 * 자동 갱신이 실패한 날에는 전날 시각이 그대로 보이므로, 사용자도 정보가 언제 것인지 알 수 있다.
 * 수집은 성공했는데 정규화가 실패한 드문 날에는 실제 화면 데이터보다 늦은 시각이 보일 수 있다
 * (정규화는 실패하면 통째로 되돌리므로 화면 데이터는 그 이전 것이다).
 *
 * 배경: docs/decisions.md D-019 · D-023 · D-029
 */
@RestController
@RequestMapping("/api/v1/data-status")
public class DataStatusController {

    private final CollectRunStore runs;

    public DataStatusController(CollectRunStore runs) {
        this.runs = runs;
    }

    @GetMapping
    public DataStatusResponse status() {
        return new DataStatusResponse(runs.lastSuccessStartedAt(Source.YOUTH).orElse(null));
    }
}
