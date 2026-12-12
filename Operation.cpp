// Operation.cpp (C++ 초저지연 코어 엔진 v0.3.0)
namespace operation_detail {

const double PI = 3.14159265358979323846;

inline double sin_cos_term(double x, bool sine) {
    x -= 2.0 * PI * static_cast<int>(x / (2.0 * PI));
    if (x > PI) x -= 2.0 * PI;
    if (x < -PI) x += 2.0 * PI;

    double term = sine ? x : 1.0;
    double sum = term;
    for (int n = 1; n <= 16; ++n) {
        term *= -(x * x) / (double)((sine ? 2 * n : (2 * n - 1)) *
                                    (sine ? (2 * n + 1) : (2 * n)));
        sum += term;
    }
    return sum;
}

inline double cos_approx(double x) { return sin_cos_term(x, false); }
inline double sin_approx(double x) { return sin_cos_term(x, true); }

inline int round_to_int(double value) {
    if (value >= 0.0) return static_cast<int>(value + 0.5);
    return static_cast<int>(value - 0.5);
}

}

extern "C" {

    using namespace operation_detail;

    struct TowerInput {
        int id;
        int role;          // 0: DPS, 1: ECO, 2: SUP
        int lv_top;
        int lv_bot;
        int dual_path;
        double z0_real;
        double z0_imag;
    };

    struct TacticalResult {
        int id;
        double avg_tier;
        double priority_score;
        double lag_value;
        int missing_crosspath;
        int z_new_x;
        int z_new_y;
    };

    // [신규 구조체] 웨이브 스킵 & 타겟팅 퀀트 연산 결과
    struct WaveQuantResult {
        double total_est_dps;     // 현재 배치 타워 추정 총 DPS
        double time_to_kill;      // 보스 처치 예상 시간(초)
        int safe_to_skip;         // 1: 안전 스킵 가능, 0: 스킵 위험
        double leak_margin_pct;   // 기지 방치 마지노선 여유율 (%)
    };

    // 1. [M] 히든 업그레이드 레이더 & 복소평면 좌표 변환
    __declspec(dllexport) int compute_tactical_radar(
        TowerInput* towers, int count,
        double center_x, double center_y,
        double zoom, double angle_deg,
        double shift_x, double shift_y,
        TacticalResult* out_results
    ) {
        if (count <= 0 || towers == nullptr || out_results == nullptr) return 0;

        double total_tier = 0.0;
        for (int i = 0; i < count; ++i) {
            total_tier += (towers[i].lv_top + towers[i].lv_bot);
        }
        double avg_tier = total_tier / count;

        double theta_rad = angle_deg * (PI / 180.0);
        double cos_theta = cos_approx(theta_rad);
        double sin_theta = sin_approx(theta_rad);

        for (int i = 0; i < count; ++i) {
            int cur_tier = towers[i].lv_top + towers[i].lv_bot;
            double lag = avg_tier - cur_tier;
            double weight = (towers[i].role == 2) ? 2.0 : 1.0;

            int miss_cp = 0;
            double score = 0.0;
            if (lag > 0.0) {
                score = lag * weight;
            } else if (towers[i].dual_path == 1 && (towers[i].lv_top == 0 || towers[i].lv_bot == 0)) {
                miss_cp = 1;
                score = 0.8 * weight;
            }

            double dx = towers[i].z0_real - center_x;
            double dy = towers[i].z0_imag - center_y;
            double scaled_cos = zoom * cos_theta;
            double scaled_sin = zoom * sin_theta;
            double rotated_x = dx * scaled_cos - dy * scaled_sin;
            double rotated_y = dx * scaled_sin + dy * scaled_cos;

            out_results[i].id = towers[i].id;
            out_results[i].avg_tier = avg_tier;
            out_results[i].priority_score = score;
            out_results[i].lag_value = lag;
            out_results[i].missing_crosspath = miss_cp;
            out_results[i].z_new_x = round_to_int(center_x + rotated_x + shift_x);
            out_results[i].z_new_y = round_to_int(center_y + rotated_y + shift_y);
        }
        return count;
    }

    // 2. [신규 C++ 연산] [V] 퀀트 스킵 타이머 & 방치 마지노선 계산
    __declspec(dllexport) int compute_wave_quant(
        TowerInput* towers, int count,
        double wave_boss_hp, double path_length_sec,
        double base_hp_pct, WaveQuantResult* out_quant
    ) {
        if (count <= 0 || towers == nullptr || out_quant == nullptr) return 0;

        double raw_dps = 0.0;
        double sup_buff = 1.0;

        for (int i = 0; i < count; ++i) {
            int tier = towers[i].lv_top + towers[i].lv_bot;
            if (towers[i].role == 0) {
                raw_dps += (tier * tier * 45.0) + 30.0; // 티어 비례 비선형 DPS 모델
            } else if (towers[i].role == 2) {
                sup_buff += (tier * 0.08); // 서포트 버프 계수 누적
            }
        }

        double total_dps = raw_dps * sup_buff;
        double ttk = (total_dps > 0.0) ? (wave_boss_hp / total_dps) : 999.0;
        double margin = ((path_length_sec - ttk) / path_length_sec) * 100.0 + (base_hp_pct * 0.25);

        out_quant->total_est_dps = total_dps;
        out_quant->time_to_kill = ttk;
        out_quant->safe_to_skip = (ttk < path_length_sec * 0.72) ? 1 : 0;
        out_quant->leak_margin_pct = (margin > 100.0) ? 100.0 : ((margin < 0.0) ? 0.0 : margin);
        return 1;
    }
}
