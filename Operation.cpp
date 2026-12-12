// Keep this source self-contained so it does not depend on an IntelliSense/C++
// include-path configuration for standard-library headers.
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

    // Python Data.py의 TowerInput 구조체와 1:1 매칭
    struct TowerInput {
        int id;
        int role;          // 0: DPS(공격), 1: ECO(경제), 2: SUP(서포트 최우선 가중치)
        int lv_top;
        int lv_bot;
        int dual_path;     // 1: TDX 이중 경로, 0: 단일 경로
        double z0_real;    // 초기 X 좌표 (실수부)
        double z0_imag;    // 초기 Y 좌표 (허수부)
    };

    // Python Data.py의 TacticalResult 구조체와 1:1 매칭
    struct TacticalResult {
        int id;
        double avg_tier;
        double priority_score;
        double lag_value;
        int missing_crosspath;
        int z_new_x;
        int z_new_y;
    };

    // [C++ 핵심 연산 함수] 평균 티어 계산 + SUP 가중치 + 복소평면(z = x + iy) 오일러 좌표 변환
    __declspec(dllexport) int compute_tactical_radar(
        TowerInput* towers,
        int count,
        double center_x,
        double center_y,
        double zoom,
        double angle_deg,
        double shift_x,
        double shift_y,
        TacticalResult* out_results
    ) {
        if (count <= 0 || towers == nullptr || out_results == nullptr) {
            return 0;
        }

        // 1. 전체 배치 타워 평균 투자 티어 계산
        double total_tier = 0.0;
        for (int i = 0; i < count; ++i) {
            total_tier += (towers[i].lv_top + towers[i].lv_bot);
        }
        double avg_tier = total_tier / count;

        // 2. 복소평면 회전·스케일 연산자 생성: R = s * e^(i * theta)
        double theta_rad = angle_deg * (PI / 180.0);
        double cos_theta = cos_approx(theta_rad);
        double sin_theta = sin_approx(theta_rad);

        // 3. 각 타워별 우선순위 점수 및 보정된 화면 좌표 산출
        for (int i = 0; i < count; ++i) {
            int cur_tier = towers[i].lv_top + towers[i].lv_bot;
            double lag = avg_tier - cur_tier;
            double weight = (towers[i].role == 2) ? 2.0 : 1.0; // SUP 서포트 타워 2배 가중치

            int miss_cp = 0;
            double score = 0.0;

            if (lag > 0.0) {
                score = lag * weight;
            } else if (towers[i].dual_path == 1 && (towers[i].lv_top == 0 || towers[i].lv_bot == 0)) {
                miss_cp = 1;
                score = 0.8 * weight;
            }

            // 복소수 좌표 변환 공식: z_new = z_c + (z0 - z_c) * s * e^(i*theta) + delta_T
            // (a + ib) * (s cos(theta) + i s sin(theta))를 실수 연산으로 계산
            double dx = towers[i].z0_real - center_x;
            double dy = towers[i].z0_imag - center_y;
            double scaled_cos = zoom * cos_theta;
            double scaled_sin = zoom * sin_theta;
            double rotated_x = dx * scaled_cos - dy * scaled_sin;
            double rotated_y = dx * scaled_sin + dy * scaled_cos;
            double z_new_x = center_x + rotated_x + shift_x;
            double z_new_y = center_y + rotated_y + shift_y;

            out_results[i].id = towers[i].id;
            out_results[i].avg_tier = avg_tier;
            out_results[i].priority_score = score;
            out_results[i].lag_value = lag;
            out_results[i].missing_crosspath = miss_cp;
            out_results[i].z_new_x = round_to_int(z_new_x);
            out_results[i].z_new_y = round_to_int(z_new_y);
        }

        return count;
    }
}
