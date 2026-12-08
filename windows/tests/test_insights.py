import json
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

from niannian_desktop.api import ApiClient, ApiError
from niannian_desktop.insights import summarize_weekly_payload


def test_report_reason_and_owner_survive_access_token_refresh():
    client = ApiClient('http://localhost:8000')
    client.access_token, client.refresh_token = 'old', 'refresh'
    calls = []
    def exchange(method, path, **kwargs):
        calls.append((method, path, kwargs))
        if len(calls) == 1:
            raise ApiError(401, 'AUTH_TOKEN_EXPIRED', 'expired')
        if path == '/v1/auth/refresh':
            return {'access_token': 'new', 'refresh_token': 'renewed'}
        return {'text': '交流观察线索'}
    client._exchange = exchange
    assert client.weekly_report('family', 'elder', '2026-10-19', 'FOLLOW_UP')['text'] == '交流观察线索'
    assert calls[0][2]['access_reason'] == calls[2][2]['access_reason'] == 'FOLLOW_UP'
    query = parse_qs(urlsplit(calls[2][1]).query)
    assert query['owner_user_id'] == ['elder'] and query['timezone'] == ['Asia/Shanghai']


def test_report_sends_access_reason_header_and_weather_only_city_id():
    client = ApiClient('http://localhost:8000'); client.access_token = 'test-token'
    class Response:
        def __enter__(self): return self
        def __exit__(self, *_): pass
        def read(self): return json.dumps({'text': '交流观察线索'}).encode()
    with patch.object(client._opener, 'open', return_value=Response()) as opened:
        client.weekly_report('family', 'elder', '2026-10-19', 'FAMILY_CHECK_IN')
        assert opened.call_args.args[0].get_header('X-access-reason') == 'FAMILY_CHECK_IN'
        client.weather_current(1816670)
        query = parse_qs(urlsplit(opened.call_args.args[0].full_url).query)
        assert query == {'city_id': ['1816670']}


def test_summarize_weekly_payload_builds_chart_and_kpi_fields():
    payload = {
        'current': {
            'period': {'start': '2026-10-19', 'end_exclusive': '2026-10-26'},
            'interaction': {
                'sessions': 3, 'turns': 8, 'active_seconds': 240, 'night_turns': 1, 'simulated_turns': 0,
                'days': [{'date': '2026-10-19', 'turns': 5, 'sessions': 2, 'active_seconds': 150}],
                'hourly_turns': [0] * 14 + [5] + [0] * 9,
                'emotions': {'开心': 2, '难过': 0},
                'repeated_topics': [{'topic': '包饺子', 'sessions': 2}],
            },
            'reminders': {'total': 2, 'feedback': {'DONE': 2, 'LATER': 0, 'SKIPPED': 0, 'PENDING': 0, 'NO_RESPONSE': 0}},
            'attention': None,
            'notice': '交流观察线索',
            'missing_data': [],
            'methodology': '',
        },
        'comparison': {'sessions_delta': 1, 'turns_delta': 3, 'active_seconds_delta': 60},
        'highlights': {'headline': '本周聊得很开心。', 'badges': [{'icon': '☀️', 'label': '午后茶话会'}]},
        'text': 'fallback',
    }
    summary = summarize_weekly_payload(payload)
    assert summary['period_label'] == '2026-10-19 ~ 2026-10-25'
    assert summary['active_minutes'] == 4.0 and summary['peak_date'] == '2026-10-19'
    assert summary['time_slots'][1]['turns'] == 5
    assert summary['badges'][0]['label'] == '午后茶话会'
