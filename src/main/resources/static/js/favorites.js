// 즐겨찾기 저장소 (12/23, D-035). 첫 화면(index.html)과 상세 페이지(templates/policy.html)가 같이 쓴다.
//
//  - 이 브라우저의 localStorage 에만 저장한다. 서버로 보내지 않고, 저장 횟수도 세지 않는다 → 서버는 누가 무엇을 저장했는지 모른다.
//  - 정책 번호와 함께 저장할 때의 제목 · 분류 · 출처 · 접수 시작일 · 마감일을 적어 둔다(스냅샷).
//    목록 창을 열 때 서버에 정책을 하나씩 다시 묻지 않기 위해서다(상세 조회는 1분 30번 제한).
//    대신 저장한 뒤 바뀐 정보는 반영되지 않는다 → 목록 창에 안내하고, 최신 정보는 상세 페이지에서 본다.
//  - 저장된 값은 누구나(브라우저 개발자 도구로) 고칠 수 있다 → 읽을 때마다 모양을 다시 확인하고, 화면에는 textContent 로만 넣는다.
//  - 저장공간을 쓸 수 없는 브라우저(일부 사생활 보호 모드 · 용량 초과)에서는 조용히 실패하고 available() 이 false 다.
(function (global) {
  "use strict";

  const KEY = "chajaga.favorites.v1";
  const MAX = 200;
  const listeners = [];

  function text(value, max) {
    return typeof value === "string" && value.trim() !== "" ? value.trim().slice(0, max) : null;
  }

  function isoDate(value) {
    return typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) ? value : null;
  }

  // 저장된 한 건의 모양을 확인한다. 틀리면 null (그 건은 버린다)
  function clean(item) {
    if (!item || typeof item !== "object") return null;
    const id = Number(item.id);
    if (!Number.isSafeInteger(id) || id <= 0) return null;
    return {
      id: id,
      title: text(item.title, 300) || "(제목 없음)",
      category: text(item.category, 200),
      source: text(item.source, 20),
      start: isoDate(item.start),
      end: isoDate(item.end),
      periodCheck: item.periodCheck === true,
      savedAt: typeof item.savedAt === "number" && isFinite(item.savedAt) ? item.savedAt : 0
    };
  }

  function read() {
    let raw = null;
    try {
      raw = global.localStorage.getItem(KEY);
    } catch (e) {
      return [];
    }
    if (!raw) return [];
    try {
      const data = JSON.parse(raw);
      const items = data && Array.isArray(data.items) ? data.items : [];
      const seen = new Set();
      const out = [];
      for (const item of items) {
        const c = clean(item);
        if (c && !seen.has(c.id)) {
          seen.add(c.id);
          out.push(c);
        }
      }
      return out.slice(0, MAX);
    } catch (e) {
      return [];   // 깨진 값은 빈 목록으로 본다(다음 저장 때 덮어쓴다)
    }
  }

  function write(items) {
    try {
      global.localStorage.setItem(KEY, JSON.stringify({ v: 1, items: items }));
      return true;
    } catch (e) {
      return false;
    }
  }

  function notify() {
    const items = read();
    for (const fn of listeners) {
      try { fn(items); } catch (e) { /* 한 곳의 오류가 다른 곳을 막지 않게 */ }
    }
  }

  const api = {
    MAX: MAX,

    // 저장공간을 쓸 수 있는지 (한 번 써 보고 지운다)
    available: function () {
      try {
        const probe = KEY + ".probe";
        global.localStorage.setItem(probe, "1");
        global.localStorage.removeItem(probe);
        return true;
      } catch (e) {
        return false;
      }
    },

    // 저장된 목록 (저장한 순서, 최근 것이 앞)
    list: read,

    has: function (id) {
      const n = Number(id);
      return read().some(function (item) { return item.id === n; });
    },

    // 성공하면 true. 상한(200개)이거나 저장공간 오류면 false
    add: function (snapshot) {
      const c = clean(Object.assign({}, snapshot, { savedAt: Date.now() }));
      if (!c) return false;
      const items = read().filter(function (item) { return item.id !== c.id; });
      if (items.length >= MAX) return false;
      items.unshift(c);
      const ok = write(items);
      notify();
      return ok;
    },

    remove: function (id) {
      const n = Number(id);
      const ok = write(read().filter(function (item) { return item.id !== n; }));
      notify();
      return ok;
    },

    // 누를 때마다 저장 ↔ 해제. 결과: true(저장됨) · false(해제됨) · null(저장 실패)
    toggle: function (snapshot) {
      if (api.has(snapshot.id)) {
        api.remove(snapshot.id);
        return false;
      }
      return api.add(snapshot) ? true : null;
    },

    // 목록이 바뀌면 부른다 (이 탭에서 바꿨을 때 + 다른 탭에서 바꿨을 때)
    onChange: function (fn) {
      listeners.push(fn);
    },

    // 마감일 캘린더 파일 주소 (서버가 만든다, /p/{id}/deadline.ics)
    calendarUrl: function (id) {
      return "/p/" + encodeURIComponent(id) + "/deadline.ics";
    },

    // 구글 캘린더 "일정 만들기" 주소. 하루 종일 일정 = 마감일/다음 날. 마감일이 없으면 null
    googleCalendarUrl: function (item) {
      if (!item || !isoDate(item.end)) return null;
      const next = new Date(item.end + "T00:00:00Z");
      next.setUTCDate(next.getUTCDate() + 1);
      const dates = item.end.replace(/-/g, "") + "/" + next.toISOString().slice(0, 10).replace(/-/g, "");
      const params = new URLSearchParams({
        action: "TEMPLATE",
        text: "[마감] " + item.title,
        dates: dates,
        details: "찾아가에서 추가한 신청 마감일입니다. 마감 시각과 최종 자격은 신청처에서 확인하세요.\n"
          + global.location.origin + "/p/" + item.id
      });
      return "https://calendar.google.com/calendar/render?" + params.toString();
    }
  };

  // 다른 탭에서 저장 · 해제하면 이 탭의 별 · 목록도 맞춘다
  global.addEventListener("storage", function (event) {
    if (event.key === KEY || event.key === null) notify();
  });

  global.ChajagaFavorites = api;
})(window);
