/** Answers of the Control Plane that the dashboard reads. */

export interface HealthResponse {
  service: string;
  status: string;
  version: string;
  timestamp: string;
}
