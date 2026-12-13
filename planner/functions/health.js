/** Says the service is up, without spending a question. */
export const onRequest = ({ env }) => Response.json({ up: true, planner: Boolean(env.MODEL_API_KEY) && env.PLANNER_OFF !== "1" });
